package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.ResourceType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.TrainingItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 经济引擎：资源产出、建造/升级、训练、养成、每日任务、成就。
 * 时间戳驱动，纯逻辑，UI 只需周期性调用 [tick]。
 *
 * 双轨时钟（v2.0）：建造/研究/训练走真实时间离线运行，退出后台正常倒计时；
 * 自然产出统一实时通道（离线照常产出，受仓库/暂存上限封顶）；
 * 只有兽潮农历时钟前台推进（DefenseClock）。[onResume] 结算离线产出后 [tick]
 * 完成离线期间到期的建造/训练/研究。
 * 每日任务仍按真实日历日期刷新（与游戏时钟无关）。
 */
object EconomyEngine {

    /**
     * 采集结算时长封顶（v5.0 反挂机）：离线采集最多累计 12 小时；
     * 前台 tick 逐段结算不受影响（每段远小于封顶），离线间隔在 [onResume]
     * 一次结算时按 12 小时封顶，超出部分不产出。
     */
    private const val TICK_ELAPSED_CAP_MS = 12L * 3600 * 1000

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun todayStr(now: Long) = dayFormat.format(Date(now))

    /**
     * 每小时总产量（单位：资源/小时，见 GameConfig.producePerHour）。
     * 总案 2.1 升级不停产：升级中照常按已完成等级产出（不跳过 buildStartAt）；
     * 建造中 level=0 时 producePerHour[-1] 取不到值、产量为 0。
     */
    fun productionPerHour(state: PlayerState): Resources {
        var jade = 0f
        var wood = 0f
        var dew = 0f
        for (b in state.buildings) {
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
        // v2.0：离线产出照常结算（封顶见 settleProduction）；建造/训练/研究
        // 时间戳不后移，tick 会把离线期间到期的全部完成。
        if (now > state.lastSeenAt) settleProduction(state, now)
        state.lastSeenAt = now
    }

    /**
     * 切后台/退出时调用（落盘之前）：把小时产出结算到暂停瞬间，
     * 离线产出从暂停瞬间起算不重不漏。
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
        )
        if (gain.jade > 0 || gain.wood > 0 || gain.dew > 0) {
            // 只封顶增量、不没收超容量存量（Resources.addCapped）
            state.resources = state.resources.addCapped(gain, GameConfig.storageCap(state))
            mirrorProducerStored(state, gain)
            state.earnedTotal = state.earnedTotal + gain
            bumpTask(state, "collect_jade", gain.jade)
            bumpTask(state, "collect_wood", gain.wood)
            bumpTask(state, "collect_dew", gain.dew)
        }
        state.lastSeenAt = now
    }

    /**
     * 产出暂存镜像（总案 2.2/2.3）：产出直接入 resources（不改变现有玩法），
     * 同时把同量镜像进 producerStored，按各产出建筑 bufferCap 总和封顶、
     * 且不超过现有 resources；PVP 掠夺按 producerStored 的 50% 计算。
     * EconomyEngine 小时产出与 DefenseClock 游戏日产出共用此口径，
     * 调用前须先把 gain 入 resources。
     */
    fun mirrorProducerStored(state: PlayerState, gain: Resources) {
        val mirrored = (state.producerStored + gain).capAt(GameConfig.producerBufferCap(state))
        state.producerStored = Resources(
            minOf(mirrored.jade, state.resources.jade),
            minOf(mirrored.wood, state.resources.wood),
            minOf(mirrored.dew, state.resources.dew)
        )
    }

    /** 主循环推进：实时产出、建造/升级/训练完成（离线到期一并完成）、每日刷新、成就检查 */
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

    /**
     * 顺序训练：只按队列顺序完成已到期的队首。
     * v2.0 预队列：营满时到期的队首留在队列等待入营（不超营容量、不丢失），
     * 营有空位（出征/战死/升级兽营）后下个 tick 自动入营。
     */
    private fun completeTraining(state: PlayerState, now: Long) {
        while (state.trainingQueue.isNotEmpty() && state.trainingQueue.first().finishAt <= now &&
            GameConfig.campBeastTotal(state) +
                GameConfig.beastConfig(state.trainingQueue.first().type).housingSpace <=
                GameConfig.campCapacity(state)) {
            val t = state.trainingQueue.removeAt(0)
            state.beast(t.type).count += 1
            state.trainedTotal += 1
            bumpTask(state, "train_1", 1)
            bumpTask(state, "train_2", 1)
        }
    }

    private fun completeBeastUpgrades(state: PlayerState, now: Long) {
        for (bs in state.beasts) {
            if (bs.upgradeStartAt > 0 && now - bs.upgradeStartAt >= bs.upgradeDurationMs) {
                if (bs.evolving) {
                    // 进化完成：星级+1、等级不重置（总案 3.3）
                    bs.stars += 1
                    bs.evolving = false
                    state.evolutionsTotal += 1
                } else {
                    bs.level += 1
                    state.beastUpgradesTotal += 1
                }
                bs.upgradeStartAt = 0
                bs.upgradeDurationMs = 0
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
            // v5.0 防御塔总上限（7 类塔合计，含施工中）；采集器上限已含在 buildingMaxCount
            (!GameConfig.isTower(type) ||
                GameConfig.towerCount(state) < GameConfig.towerTotalCap(GameConfig.townHallLevel(state))) &&
            // 匠人门控：同时施工数 < 匠人总数（v5.0 城墙 0 秒瞬时、不占匠人）
            (type == BuildingType.WALL || GameConfig.workerAvailable(state)) &&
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
        // v5.0 城墙 0 秒瞬时建成、不占匠人
        val instant = type == BuildingType.WALL || duration <= 0L
        state.buildings.add(BuildingState(
            uid = state.nextUid++, type = type, level = if (instant) 1 else 0,
            gridX = gx, gridY = gy, footprintW = fw, footprintH = fh,
            buildStartAt = if (instant) 0L else now,
            buildDurationMs = if (instant) 0L else duration
        ))
        if (instant) bumpTask(state, "upgrade_1", 1)
        return true
    }

    /**
     * 从 level 升到 level+1 的造价 = cost[level]（cost[i]=达到 Lv.(i+1) 造价，
     * fix8 新语义）；满级时钳到最后一项避免越界（canUpgrade 已拦截满级）。
     */
    fun upgradeCost(type: BuildingType, level: Int): Resources {
        val cost = GameConfig.buildingConfig(type).cost
        return cost[level.coerceIn(0, cost.lastIndex)]
    }

    /**
     * 灵韵星盘 15B「聚宝司南」全局减费（v5.0）：账号内有任一座 15 级 B 分支
     * 灵韵星盘时，建筑/防御塔升级灵木造价 -8%（不含大殿、城墙、陷阱、研究、训练；
     * 同一账号不叠加）。只减灵木部分，其余资源原价。
     */
    fun lingyunGlobalDiscount(state: PlayerState): Boolean = state.buildings.any {
        it.type == BuildingType.LINGYUN_DISK && it.level >= 15 && it.branch == 2
    }

    fun upgradeCost(state: PlayerState, b: BuildingState): Resources {
        val base = upgradeCost(b.type, b.level)
        if (b.type == BuildingType.TOWN_HALL || b.type == BuildingType.WALL) return base
        if (!lingyunGlobalDiscount(state)) return base
        return base.copy(wood = (base.wood * 0.92f).toInt())
    }

    /**
     * 建造面板条目（fix13）：新建（upgradeUid=null）或某座已放置建筑的升级。
     * cost/timeSec 为该条目实际耗材与耗时（升级含灵韵光环折扣，与扣费一致）。
     */
    data class BuildPanelEntry(
        val type: BuildingType,
        /** 升级条目对应的建筑 uid；新建条目为 null。城墙合并条目为其中一段的 uid，点击只升这一段 */
        val upgradeUid: Int?,
        /** 升级前等级（新建为 0，建成 Lv.1） */
        val fromLevel: Int,
        val cost: Resources,
        val timeSec: Int,
        val owned: Int,
        val maxCount: Int,
        /** 合并计数（fix16）：城墙同等级可升级段数合并为一条，其余建筑恒为 1 */
        val count: Int = 1
    ) {
        val isUpgrade: Boolean get() = upgradeUid != null
    }

    /**
     * 建造页条目口径（fix13，用户定）：只显示当前能新建的与能升级的，
     * 新建与升级都在本页进行。
     * - 新建：未达数量上限（owned < buildingMaxCount）的建筑类型；
     * - 升级：每个已放置、未施工、level>=1 且 level < min(maxLevel, 大殿门控 maxLevelFor)
     *   的建筑实例（已达上限/满级/施工中/被大殿等级卡住的不显示）；
     * - 资源/匠人不足不排除（条目置灰，点击走 toast 提示）；
     * - filter 按条目耗材分类（耗材含该资源），同时作用于新建与升级。
     * 顺序：按 BuildingType 顺序，每类先新建条目、再该类各实例升级条目。
     */
    fun buildPanelEntries(state: PlayerState, filter: ResourceType? = null): List<BuildPanelEntry> {
        val hallLv = GameConfig.townHallLevel(state)
        val out = mutableListOf<BuildPanelEntry>()
        for (type in BuildingType.entries) {
            val cfg = GameConfig.buildingConfig(type)
            val owned = state.buildings.count { it.type == type }
            val maxCount = GameConfig.buildingMaxCount(type, hallLv)
            // v5.0 塔总上限已满时不再显示塔新建条目（升级条目不受影响）
            val towerTotalFull = GameConfig.isTower(type) &&
                GameConfig.towerCount(state) >= GameConfig.towerTotalCap(hallLv)
            if (owned < maxCount && !towerTotalFull) {
                val cost = buildCost(type)
                if (filter == null || cost.get(filter) > 0) {
                    out.add(BuildPanelEntry(type, null, 0, cost, cfg.timeSec[0], owned, maxCount))
                }
            }
            val levelCap = minOf(cfg.maxLevel, GameConfig.maxLevelFor(state, type))
            val upgradeable = state.buildings.filter {
                it.type == type && it.placed() && it.buildStartAt == 0L &&
                    it.level >= 1 && it.level < levelCap
            }
            if (type == BuildingType.WALL) {
                // fix16：同等级城墙合并为一条升级条目并计数，不再一段占一栏；
                // 代表 uid 取该等级最小 uid，点击只升其中一段（二次确认口径不变），
                // 升完后该等级计数减一、下一等级计数加一，条目即时刷新。
                for ((level, group) in upgradeable.groupBy { it.level }.toSortedMap()) {
                    val rep = group.minByOrNull { it.uid } ?: continue
                    val cost = upgradeCost(state, rep)
                    if (filter != null && cost.get(filter) <= 0) continue
                    out.add(
                        BuildPanelEntry(
                            type, rep.uid, level, cost,
                            cfg.timeSec[level.coerceIn(0, cfg.timeSec.lastIndex)],
                            owned, maxCount, count = group.size
                        )
                    )
                }
            } else {
                for (b in upgradeable) {
                    val cost = upgradeCost(state, b)
                    if (filter != null && cost.get(filter) <= 0) continue
                    out.add(
                        BuildPanelEntry(
                            type, b.uid, b.level, cost,
                            cfg.timeSec[b.level.coerceIn(0, cfg.timeSec.lastIndex)], owned, maxCount
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * 重开保留待放置建筑的建造页分组（fix16）：同等级城墙合并为一条并
     * 计数（代表下标取该组第一个，点击放置其中一段），其余建筑逐座一条；
     * 顺序按首次出现。index 为 pendingBuildings 下标（放置流程不变）。
     */
    data class PendingBuildGroup(
        val index: Int,
        val type: BuildingType,
        val level: Int,
        val count: Int
    )

    fun pendingBuildGroups(state: PlayerState): List<PendingBuildGroup> {
        val out = mutableListOf<PendingBuildGroup>()
        val wallGroupAt = mutableMapOf<Int, Int>() // 城墙等级 -> out 下标
        state.pendingBuildings.forEachIndexed { index, pb ->
            if (pb.type == BuildingType.WALL) {
                val at = wallGroupAt[pb.level]
                if (at != null) {
                    out[at] = out[at].copy(count = out[at].count + 1)
                    return@forEachIndexed
                }
                wallGroupAt[pb.level] = out.size
            }
            out.add(PendingBuildGroup(index, pb.type, pb.level, 1))
        }
        return out
    }

    /**
     * 已放置城墙按等级合并计数（fix16，建筑详情页用）：等级升序，
     * 只含已放置段（待放置保留段另见 [pendingBuildGroups]）。
     */
    fun wallLevelCounts(state: PlayerState): Map<Int, Int> =
        state.buildings
            .filter { it.type == BuildingType.WALL && it.placed() && it.level >= 1 }
            .groupingBy { it.level }.eachCount().toSortedMap()

    fun canUpgrade(state: PlayerState, b: BuildingState): Boolean {
        val cfg = GameConfig.buildingConfig(b.type)
        return b.buildStartAt == 0L && b.level < cfg.maxLevel &&
            // 大殿门控：非大殿建筑最高等级 = min(15, 大殿等级)
            b.level < GameConfig.maxLevelFor(state, b.type) &&
            // 匠人门控：同时施工数 < 匠人总数（v5.0 城墙升级 0 秒不占匠人）
            (b.type == BuildingType.WALL || GameConfig.workerAvailable(state)) &&
            TestMode.canAfford(state, upgradeCost(state, b))
    }

    fun startUpgrade(state: PlayerState, uid: Int, now: Long): Boolean {
        val b = state.buildings.firstOrNull { it.uid == uid } ?: return false
        if (!canUpgrade(state, b)) return false
        val cfg = GameConfig.buildingConfig(b.type)
        TestMode.spend(state, upgradeCost(state, b))
        // 升级耗时 = timeSec[level]（达到下一等级的耗时）；城墙全等级 0 秒瞬时完成
        val durationMs = cfg.timeSec[b.level.coerceIn(0, cfg.timeSec.lastIndex)] * 1000L
        if (durationMs <= 0L) {
            b.level += 1
            b.popStartAt = now
            state.upgradesTotal += 1
            bumpTask(state, "upgrade_1", 1)
            bumpTask(state, "upgrade_2", 1)
        } else {
            b.buildStartAt = now
            b.buildDurationMs = durationMs
        }
        return true
    }

    // ---------------- 升级二次确认（fix15） ----------------

    /**
     * 升级确认弹窗信息（fix15）：详情页与建造页内升级统一先弹确认，
     * 不再点按钮直接升级。cost 为实际扣费口径（upgradeCost(state,b)，
     * 含灵韵折扣）；timeSec 为升到下一级耗时（城墙 0 秒）。
     */
    data class UpgradeConfirm(
        val uid: Int,
        val type: BuildingType,
        val fromLevel: Int,
        val toLevel: Int,
        val cost: Resources,
        val timeSec: Int
    )

    /**
     * 可弹升级确认的建筑才返回信息：已放置、未施工、level>=1 且未达
     * min(满级, 大殿门控)；施工中/满级/被门控卡住/未放置返回 null。
     * 资源/匠人不足不排除（UI 先 toast 提示，不弹确认）。
     */
    fun upgradeConfirm(state: PlayerState, uid: Int): UpgradeConfirm? {
        val b = state.buildings.firstOrNull { it.uid == uid } ?: return null
        val cfg = GameConfig.buildingConfig(b.type)
        val levelCap = minOf(cfg.maxLevel, GameConfig.maxLevelFor(state, b.type))
        if (!b.placed() || b.buildStartAt != 0L || b.level < 1 || b.level >= levelCap) return null
        return UpgradeConfirm(
            uid = b.uid, type = b.type,
            fromLevel = b.level, toLevel = b.level + 1,
            cost = upgradeCost(state, b),
            timeSec = cfg.timeSec[b.level.coerceIn(0, cfg.timeSec.lastIndex)]
        )
    }

    // ---------------- 城墙连续新建（fix15） ----------------

    /**
     * 城墙连续放置判定：放下一段后还能否直接放下一段。
     * 资源不足或到达上限（大殿表城墙上限）即停；城墙不占匠人。
     * 返回 null 表示可继续，否则为停止原因文案。
     */
    fun wallContinueStopReason(state: PlayerState): String? {
        val owned = state.buildings.count { it.type == BuildingType.WALL }
        val cap = GameConfig.buildingMaxCount(
            BuildingType.WALL, GameConfig.townHallLevel(state)
        )
        if (owned >= cap) return "城墙已达上限（$owned/$cap），连续放置结束"
        if (!TestMode.canAfford(state, buildCost(BuildingType.WALL))) {
            return "灵木不足，城墙连续放置结束（已建 $owned/$cap）"
        }
        return null
    }

    fun canContinueWall(state: PlayerState): Boolean = wallContinueStopReason(state) == null

    /**
     * 连续放置的下一段预览落点：以刚放下的城墙为中心向外找最近可放格，
     * 优先四邻，再按距离扩圈；全图无可放格返回 null（UI 退出放置模式）。
     * 无方向时四邻顺序东→南→西→北（fix15 口径）。
     */
    fun nextWallSpot(state: PlayerState, gx: Int, gy: Int): Pair<Int, Int>? =
        nextWallSpot(state, gx, gy, 1, 0)

    /**
     * 带方向记忆的下一段落点（fix16）：优先沿当前放置方向 (dirX, dirY)
     * 续放——用户拖预览拐弯后，连续放置顺着新方向走，不再每段都回
     * 东向、换方向要重新拖动定位。方向格被占时依次试右转、左转、
     * 回头四邻，再扩圈找最近可放格。
     */
    fun nextWallSpot(
        state: PlayerState, gx: Int, gy: Int, dirX: Int, dirY: Int
    ): Pair<Int, Int>? {
        val dirs = if (dirX == 0 && dirY == 0) {
            listOf(1 to 0, 0 to 1, -1 to 0, 0 to -1)
        } else {
            // 当前方向起顺时针四邻（东向时即 fix15 的东→南→西→北）：
            // 方向格被占先拐弯、最后才回头
            listOf(
                dirX to dirY,
                -dirY to dirX,
                -dirX to -dirY,
                dirY to -dirX
            )
        }
        for ((dx, dy) in dirs) {
            if (canPlaceAt(state, BuildingType.WALL, gx + dx, gy + dy)) {
                return (gx + dx) to (gy + dy)
            }
        }
        for (r in 1..GameConfig.GRID_N) { // r=1 含对角（四邻已在上面优先）
            val ring = mutableListOf<Pair<Int, Int>>()
            for (dy in -r..r) for (dx in -r..r) {
                if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != r) continue
                ring.add(dx to dy)
            }
            ring.sortBy { it.first * it.first + it.second * it.second }
            for ((dx, dy) in ring) {
                if (canPlaceAt(state, BuildingType.WALL, gx + dx, gy + dy)) {
                    return (gx + dx) to (gy + dy)
                }
            }
        }
        return null
    }

    /**
     * 放置拖动跟手吸附（fix16）：按下时记录手指网格浮点坐标与预览
     * 中心的偏移（抓取偏移），拖动中预览中心 = 手指位置 - 抓取偏移，
     * 再吸附到最近格。旧口径把预览中心直接吸附到手指所在格，按住
     * 建筑边缘拖时预览先跳一截、手指与预览错位，城墙 1×1 尤其明显
     * （录屏反馈「不跟手」）。保留偏移后手指到哪预览跟到哪、任意
     * 方向拐弯自然。fw/fh 为占地格数，返回预览左上格。
     */
    fun placeDragTarget(
        placeGx: Int, placeGy: Int,
        grabGxF: Float, grabGyF: Float,
        fingerGxF: Float, fingerGyF: Float,
        fw: Int, fh: Int
    ): Pair<Int, Int> {
        val centerOffX = (fw - 1) / 2f
        val centerOffY = (fh - 1) / 2f
        val grabOffX = grabGxF - (placeGx + centerOffX)
        val grabOffY = grabGyF - (placeGy + centerOffY)
        val gx = kotlin.math.round(fingerGxF - grabOffX - centerOffX).toInt()
        val gy = kotlin.math.round(fingerGyF - grabOffY - centerOffY).toInt()
        return gx to gy
    }

    /**
     * 城墙放置方向判定（fix16）：预览从 (fromGx, fromGy) 移到
     * (toGx, toGy) 时，取位移主轴方向为当前放置方向（拐弯即更新）；
     * 未移动或位移为零时保持 fallback。返回单位方向 (dx, dy)。
     */
    fun wallDirection(
        fromGx: Int, fromGy: Int, toGx: Int, toGy: Int,
        fallbackX: Int, fallbackY: Int
    ): Pair<Int, Int> {
        val dx = toGx - fromGx
        val dy = toGy - fromGy
        return when {
            dx == 0 && dy == 0 -> fallbackX to fallbackY
            kotlin.math.abs(dx) >= kotlin.math.abs(dy) -> (if (dx > 0) 1 else -1) to 0
            else -> 0 to (if (dy > 0) 1 else -1)
        }
    }

    // ---------------- 训练 / 养成 ----------------

    /** 麒麟限带校验：营中 + 队列 + 新增麒麟数 ≤ maxQilin（升灵台 15 级为 2） */
    private fun qilinLimitOk(state: PlayerState, adding: Int): Boolean =
        state.beast(BeastType.QILIN).count +
            state.trainingQueue.count { it.type == BeastType.QILIN } + adding <= GameConfig.maxQilin(state)

    /**
     * 单只训练耗时（v5.0）：12 × 人口 × max(0.80, 1 - 0.02×(异兽巢等级-1)) 秒，
     * 不随异兽等级/星级涨（TH15 满编 290 人口、巢满级约 46 分钟）。
     */
    fun trainSeconds(state: PlayerState, type: BeastType): Double {
        val pop = GameConfig.beastConfig(type).housingSpace
        val nestLv = GameConfig.nestLevel(state).coerceAtLeast(1)
        return 12.0 * pop * maxOf(0.80, 1.0 - 0.02 * (nestLv - 1))
    }

    private fun trainDurationMs(state: PlayerState, type: BeastType): Long =
        Math.round(trainSeconds(state, type) * 1000.0)

    fun canTrain(state: PlayerState, type: BeastType): Boolean {
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        return GameConfig.isBeastUnlocked(state, type) &&
            bs.upgradeStartAt == 0L &&
            // v2.0 预队列：只校验预队列人口 ≤ 兽营容量（独立于营内人口，满营可造第二波）
            GameConfig.trainingQueuePopulation(state) + cfg.housingSpace <= GameConfig.trainingQueueCap(state) &&
            (type != BeastType.QILIN || qilinLimitOk(state, 1)) &&
            (TestMode.enabled || state.resources.dew >= cfg.trainDew)
    }

    fun startTrain(state: PlayerState, type: BeastType, now: Long): Boolean {
        if (!canTrain(state, type)) return false
        val cfg = GameConfig.beastConfig(type)
        if (!TestMode.enabled) state.resources = state.resources.with(com.shanhai.tribe.core.model.ResourceType.DEW, state.resources.dew - cfg.trainDew)
        // 顺序训练：完成时刻在现有队列尾部之后顺延
        val duration = trainDurationMs(state, type)
        val tail = maxOf(now, state.trainingQueue.maxOfOrNull { it.finishAt } ?: now)
        state.trainingQueue.add(TrainingItem(type, tail + duration, duration))
        return true
    }

    /**
     * 批量训练：整批校验后一次性入队扣费——全部已解锁、预队列人口上限（=兽营容量，独立于营内人口）、麒麟限带、灵露总额任一不满足整批拒绝。
     * 队列内顺序训练：完成时刻在现有队列尾部之后逐个顺延（耗时含巢训练加速）。
     */
    fun canTrainBatch(state: PlayerState, types: List<BeastType>): Boolean {
        if (types.isEmpty()) return false
        if (types.any { !GameConfig.isBeastUnlocked(state, it) || state.beast(it).upgradeStartAt != 0L }) return false
        val batchPop = types.sumOf { GameConfig.beastConfig(it).housingSpace }
        // v2.0 预队列：整批只校验预队列上限（=兽营容量），不与营内人口相加
        if (GameConfig.trainingQueuePopulation(state) + batchPop > GameConfig.trainingQueueCap(state)) return false
        if (!qilinLimitOk(state, types.count { it == BeastType.QILIN })) return false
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
            val duration = trainDurationMs(state, type)
            tail += duration
            state.trainingQueue.add(TrainingItem(type, tail, duration))
        }
        return true
    }

    /**
     * 异兽升级门控（v5.0）：等级 < min(大殿等级, 升灵台侧上限)；
     * 无升灵台时上限为 0、不可升级。星级不再卡等级上限。
     */
    /** 升灵台当前进行中的任务（升级/进化互斥，一次只能进行一种，无队列不能并发）；无任务返回 null */
    fun altarBusyBeast(state: PlayerState): BeastType? =
        state.beasts.firstOrNull { it.upgradeStartAt != 0L }?.type

    fun canUpgradeBeast(state: PlayerState, type: BeastType): Boolean {
        val bs = state.beast(type)
        val cap = GameConfig.altarMaxBeastLevel(state)
        return bs.level < cap && altarBusyBeast(state) == null &&
            TestMode.canAfford(state, GameConfig.beastUpgradeCost(bs.level))
    }

    fun startBeastUpgrade(state: PlayerState, type: BeastType, now: Long): Boolean {
        if (!canUpgradeBeast(state, type)) return false
        val bs = state.beast(type)
        TestMode.spend(state, GameConfig.beastUpgradeCost(bs.level))
        bs.evolving = false
        bs.upgradeStartAt = now
        // 升级耗时除以升灵台研究速度（总案 3.2）
        bs.upgradeDurationMs =
            Math.round(GameConfig.beastUpgradeTimeSec(bs.level) * 1000.0 / GameConfig.altarResearchSpeed(state))
        return true
    }

    /**
     * 进化门控（v5.0）：星级 < min(大殿表最高星级, 升灵台侧上限)，
     * 且升灵台等级 ≥ [3,6,9,12][星级-1]、未满星、当前无升级/进化计时。
     */
    fun canEvolve(state: PlayerState, type: BeastType): Boolean {
        val bs = state.beast(type)
        val cfg = GameConfig.beastConfig(type)
        return bs.stars < cfg.maxStars &&
            bs.stars < GameConfig.altarMaxStars(state) &&
            altarBusyBeast(state) == null &&
            GameConfig.altarLevel(state) >= GameConfig.evolutionAltarReq(bs.stars) &&
            TestMode.canAfford(state, GameConfig.evolutionCost(bs.stars))
    }

    /**
     * 开始进化：扣费并以 upgradeStartAt 计时（evolving=true 区分），
     * 完成时星级+1、等级不重置（见 completeBeastUpgrades）；
     * 耗时 = evolutionTimeSec / 升灵台研究速度。
     */
    fun evolve(state: PlayerState, type: BeastType, now: Long = System.currentTimeMillis()): Boolean {
        if (!canEvolve(state, type)) return false
        val bs = state.beast(type)
        TestMode.spend(state, GameConfig.evolutionCost(bs.stars))
        bs.evolving = true
        bs.upgradeStartAt = now
        bs.upgradeDurationMs =
            Math.round(GameConfig.evolutionTimeSec(bs.stars) * 1000.0 / GameConfig.altarResearchSpeed(state))
        return true
    }

    // ---------------- 加速（fix12：删仙晶，收对应耗材×10） ----------------

    /**
     * 建筑建造/升级加速费用 = 该次建造/升级耗材 × [GameConfig.ACCEL_COST_MULTIPLIER]。
     * 建造中（level=0）按建造耗材，升级中按该次升级耗材（灵韵光环折扣口径与扣费一致）。
     */
    fun buildAccelerateCost(state: PlayerState, b: BuildingState): Resources =
        (if (b.level <= 0) buildCost(b.type) else upgradeCost(state, b)) * GameConfig.ACCEL_COST_MULTIPLIER

    fun accelerateBuild(state: PlayerState, uid: Int, now: Long): Boolean {
        val b = state.buildings.firstOrNull { it.uid == uid } ?: return false
        if (b.buildStartAt <= 0L) return false
        val remaining = (b.buildDurationMs - (now - b.buildStartAt)).coerceAtLeast(0L)
        val cost = buildAccelerateCost(state, b)
        if (!TestMode.canAfford(state, cost)) return false
        TestMode.spend(state, cost)
        completeBuilds(state, now + remaining + 1)
        return true
    }

    /** 训练整队加速费用 = 队列全部训练耗材（灵露）合计 × [GameConfig.ACCEL_COST_MULTIPLIER] */
    fun trainingQueueAccelerateCost(state: PlayerState): Resources =
        Resources(dew = state.trainingQueue.sumOf { GameConfig.beastConfig(it.type).trainDew } *
            GameConfig.ACCEL_COST_MULTIPLIER)

    /** 队列剩余总时长(ms)：队尾完成时刻 - now（空队列为 0） */
    fun trainingQueueRemainingMs(state: PlayerState, now: Long): Long =
        ((state.trainingQueue.maxOfOrNull { it.finishAt } ?: now) - now).coerceAtLeast(0L)

    /**
     * 加速训练（fix9 整队完成）：整个队列立即完成，全部入营；
     * 费用见 [trainingQueueAccelerateCost]。index 参数保留兼容旧调用，不再区分队首。
     */
    fun accelerateTraining(state: PlayerState, index: Int, now: Long): Boolean {
        if (state.trainingQueue.isEmpty()) return false
        val cost = trainingQueueAccelerateCost(state)
        if (!TestMode.canAfford(state, cost)) return false
        TestMode.spend(state, cost)
        // v2.0 预队列：加速完成但营容量装不下的留在队列（已到期，营空位后自动入营）
        val done = mutableListOf<TrainingItem>()
        while (state.trainingQueue.isNotEmpty() &&
            GameConfig.campBeastTotal(state) + done.sumOf { GameConfig.beastConfig(it.type).housingSpace } +
                GameConfig.beastConfig(state.trainingQueue.first().type).housingSpace <=
                GameConfig.campCapacity(state)) {
            done.add(state.trainingQueue.removeAt(0))
        }
        for (t in done) {
            state.beast(t.type).count += 1
            state.trainedTotal += 1
            bumpTask(state, "train_1", 1)
            bumpTask(state, "train_2", 1)
        }
        return true
    }

    /** 异兽升级/进化加速费用 = 该次升级/进化耗材 × [GameConfig.ACCEL_COST_MULTIPLIER] */
    fun beastAccelerateCost(state: PlayerState, type: BeastType): Resources {
        val bs = state.beast(type)
        val base = if (bs.evolving) GameConfig.evolutionCost(bs.stars)
            else GameConfig.beastUpgradeCost(bs.level)
        return base * GameConfig.ACCEL_COST_MULTIPLIER
    }

    fun accelerateBeastUpgrade(state: PlayerState, type: BeastType, now: Long): Boolean {
        val bs = state.beasts.firstOrNull { it.type == type } ?: return false
        if (bs.upgradeStartAt <= 0L) return false
        val remaining = (bs.upgradeDurationMs - (now - bs.upgradeStartAt)).coerceAtLeast(0L)
        val cost = beastAccelerateCost(state, type)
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
        val reward = GameConfig.dailyReward(state, GameConfig.dailyTask(id))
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
