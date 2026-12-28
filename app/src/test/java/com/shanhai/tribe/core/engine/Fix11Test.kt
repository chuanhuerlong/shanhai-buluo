package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** fix11：v2.0 数值与结构性重构（双轨时钟/匠人门控/雪球封顶/货币拆分/统一产出/平滑造价/主动获取/平衡面板/兽潮预算） */
class Fix11Test {

    private fun rich() = SaveManager.newGame().also {
        it.resources = Resources(jade = 10_000_000, wood = 10_000_000, dew = 10_000_000, crystal = 10_000)
    }

    @Test
    fun clock_two_hours_per_day_and_migration_preserves_date() {
        assertEquals(2L * 3600_000L, DefenseConfig.DAY_ONLINE_MS)
        val s = rich()
        // 旧档：6 小时/日累计到第 10 天一半
        s.clockScaleV2 = false
        s.clockOnlineMs = 10L * DefenseConfig.OLD_DAY_ONLINE_MS + DefenseConfig.OLD_DAY_ONLINE_MS / 2
        DefenseClock.sync(s)
        assertTrue(s.clockScaleV2)
        assertEquals(10L, DefenseClock.dayIndexAt(s.clockOnlineMs))
        assertEquals(DefenseConfig.DAY_ONLINE_MS / 2, s.clockOnlineMs % DefenseConfig.DAY_ONLINE_MS)
    }

    @Test
    fun offline_build_train_production_run() {
        val s = rich()
        val t0 = 1_000_000_000L
        s.lastSeenAt = t0
        // 一座施工中建筑（30 秒后完工）、一条训练（1 分钟后完成）
        val lodge = s.buildings.first { it.type == BuildingType.WOOD_LODGE }
        lodge.buildStartAt = t0; lodge.buildDurationMs = 30_000L // Lv.1 升级中，离线到期升 Lv.2
        s.trainingQueue.add(
            com.shanhai.tribe.core.model.TrainingItem(BeastType.NINE_TAIL_FOX, t0 + 60_000L, 60_000L)
        )
        val foxBefore = s.beast(BeastType.NINE_TAIL_FOX).count
        s.resources = Resources(0, 0, 0)
        s.achievements.addAll(GameConfig.ACHIEVEMENTS.map { it.id })
        val woodBefore = s.resources.wood
        // 离线 2 小时后回来：建造/训练到期完成，产出照常结算
        EconomyEngine.onResume(s, t0 + 2L * 3600_000L)
        EconomyEngine.tick(s, t0 + 2L * 3600_000L)
        assertEquals(2, lodge.level)
        assertEquals(foxBefore + 1, s.beast(BeastType.NINE_TAIL_FOX).count)
        assertTrue(s.resources.wood > woodBefore)
    }

    @Test
    fun day_production_bonus_abolished() {
        assertEquals(0f, DefenseConfig.DAY_PRODUCTION_HOURS, 0.001f)
        val s = rich()
        s.clockOnlineMs = 0L; s.clockScaleV2 = true
        val before = s.resources
        DefenseClock.advance(s, DefenseConfig.DAY_ONLINE_MS) // 推进一整游戏日
        assertEquals(before, s.resources) // 不再发游戏日产出
    }

    @Test
    fun worker_cap_and_concurrency() {
        val s = rich()
        assertEquals(2, GameConfig.workerCap(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        assertEquals(3, GameConfig.workerCap(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 10
        assertEquals(4, GameConfig.workerCap(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 14
        assertEquals(5, GameConfig.workerCap(s))
        // 施工占满匠人后不能再开新工
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 1
        val now = 5_000_000L
        assertTrue(GameConfig.workerAvailable(s))
        s.buildings.take(2).forEach { it.buildStartAt = now; it.buildDurationMs = 999_999L }
        assertEquals(2, GameConfig.workersBusy(s))
        assertFalse(GameConfig.workerAvailable(s))
        val idle = s.buildings.first { it.buildStartAt == 0L && it.type != BuildingType.TOWN_HALL }
        assertFalse(EconomyEngine.canUpgrade(s, idle))
    }

    @Test
    fun hall_gating_max_level() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 3
        assertEquals(3, GameConfig.maxLevelFor(s, BuildingType.QINGLUAN_TOWER))
        assertEquals(3, GameConfig.maxLevelFor(s, BuildingType.WOOD_LODGE))
        assertEquals(15, GameConfig.maxLevelFor(s, BuildingType.TOWN_HALL))
        val tower = com.shanhai.tribe.core.model.BuildingState(
            uid = 999, type = BuildingType.QINGLUAN_TOWER, level = 3, gridX = 0, gridY = 0
        )
        s.buildings.add(tower)
        assertFalse(EconomyEngine.canUpgrade(s, tower)) // 已达大殿门控
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 4
        assertTrue(EconomyEngine.canUpgrade(s, tower))
    }

    @Test
    fun snowball_cap_and_wall_count() {
        val s = rich()
        // 堆满塔等级：加成封顶 +30%
        repeat(20) { i ->
            s.buildings.add(
                com.shanhai.tribe.core.model.BuildingState(
                    uid = 1000 + i, type = BuildingType.QINGLUAN_TOWER, level = 15, gridX = 0, gridY = 0
                )
            )
        }
        assertEquals(1.30f, GameConfig.defenseHpBonus(s), 0.001f)
        // 城墙 1×1，上限 20×大殿等级；匠人小屋上限 1
        assertEquals(1 to 1, GameConfig.footprint(BuildingType.WALL))
        assertEquals(20, GameConfig.buildingMaxCount(BuildingType.WALL, 1))
        assertEquals(300, GameConfig.buildingMaxCount(BuildingType.WALL, 15))
        assertEquals(1, GameConfig.buildingMaxCount(BuildingType.WORKER_HUT, 15))
    }

    @Test
    fun currency_split_crystal_accelerate() {
        val cost = EconomyEngine.accelerateCost(10L * 60_000L)
        assertEquals(10, cost.crystal)
        assertEquals(0, cost.jade)
        // 仙晶无仓库上限、不可掠夺
        val capped = Resources(jade = 99999, wood = 99999, dew = 99999, crystal = 777)
            .addCapped(Resources(crystal = 5), Resources(jade = 100, wood = 100, dew = 100))
        assertEquals(782, capped.crystal)
        assertEquals(Resources.ZERO, GameConfig.resourceLoot(BuildingType.JADE_MINE, 1)
            .copy(jade = 0, wood = 0, dew = 0))
    }

    @Test
    fun production_anchors() {
        fun prod(type: BuildingType, lv: Int) =
            GameConfig.buildingConfig(type).producePerHour[lv - 1]
        assertEquals(40, prod(BuildingType.WOOD_LODGE, 1))
        assertEquals(180, prod(BuildingType.WOOD_LODGE, 5))
        assertEquals(550, prod(BuildingType.DEW_SPRING, 10))
        assertEquals(1200, prod(BuildingType.WOOD_LODGE, 15))
        assertEquals(10, prod(BuildingType.JADE_MINE, 1))
        assertEquals(45, prod(BuildingType.JADE_MINE, 5))
        assertEquals(140, prod(BuildingType.JADE_MINE, 10))
        assertEquals(320, prod(BuildingType.JADE_MINE, 15))
        // 掠夺保护封顶 30%
        val s = rich()
        s.buildings.filter { GameConfig.isResourceBuilding(it.type) }.forEach { it.level = 15 }
        assertTrue(GameConfig.lootProtection(s) <= 0.30f + 0.001f)
    }

    @Test
    fun smooth_cost_and_time_curves() {
        for (type in BuildingType.entries) {
            val cfg = GameConfig.buildingConfig(type)
            assertEquals(15, cfg.cost.size)
            assertEquals(15, cfg.timeSec.size)
            var prev = 0
            for (c in cfg.cost) {
                val main = maxOf(c.jade, c.wood, c.dew)
                assertTrue("$type cost monotonic", main > prev)
                prev = main
            }
            for (i in 1 until cfg.timeSec.size) {
                assertTrue("$type time monotonic", cfg.timeSec[i] > cfg.timeSec[i - 1])
            }
        }
        // 耗时表锚点
        val fn = GameConfig.buildingConfig(BuildingType.WOOD_LODGE).timeSec
        assertEquals(30, fn[0]); assertEquals(2700, fn[4]); assertEquals(108000, fn[14])
        val tw = GameConfig.buildingConfig(BuildingType.QINGLUAN_TOWER).timeSec
        assertEquals(60, tw[0]); assertEquals(3600, tw[4]); assertEquals(144000, tw[14])
        // 突破节点灵玉 = 主材 25%（文档 20%~30%）
        val c5 = GameConfig.buildingConfig(BuildingType.QINGLUAN_TOWER).cost[4]
        assertTrue(c5.jade in (c5.wood * 0.20).toInt()..(c5.wood * 0.30).toInt() + 1)
    }

    @Test
    fun active_acquisition_calibration() {
        // 兽潮奖励系数 木1.60/露0.85/玉0.40 + 首通仙晶
        val r = DefenseConfig.waveReward(1000f)
        assertEquals(1600, r.wood); assertEquals(850, r.dew); assertEquals(400, r.jade)
        val zhongyuan = DefenseConfig.FESTIVALS.first { it.id == "zhongyuan" }
        val chuxi = DefenseConfig.FESTIVALS.first { it.id == "chuxi" }
        assertEquals(50, DefenseConfig.waveReward(1000f, zhongyuan, firstClear = true).crystal)
        assertEquals(100, DefenseConfig.waveReward(1000f, chuxi, firstClear = true).crystal)
        assertEquals(0, DefenseConfig.waveReward(1000f, zhongyuan, firstClear = false).crystal)
        // 战役掠夺 = 小时产出×8，大殿 +40%
        assertEquals(8f, GameConfig.BATTLE_RESOURCE_HOURS, 0.001f)
        assertEquals(0.4f, GameConfig.BATTLE_HALL_LOOT_BONUS, 0.001f)
        assertEquals(40 * 8, GameConfig.resourceLoot(BuildingType.WOOD_LODGE, 1).wood)
        // 每日任务挂大殿等级
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 4
        val woodTask = GameConfig.DAILY_TASKS.first { it.reward.wood > 0 }
        val dewTask = GameConfig.DAILY_TASKS.first { it.reward.dew > 0 }
        val jadeTask = GameConfig.DAILY_TASKS.first { it.reward.jade > 0 }
        assertEquals(600, GameConfig.dailyReward(s, woodTask).wood)
        assertEquals(400, GameConfig.dailyReward(s, dewTask).dew)
        assertEquals(160, GameConfig.dailyReward(s, jadeTask).jade)
    }

    @Test
    fun tower_beast_panels() {
        fun dps(type: BuildingType, lv: Int): Float {
            val cfg = GameConfig.buildingConfig(type)
            return cfg.damage[lv - 1] / cfg.atkInterval
        }
        assertTrue(abs(dps(BuildingType.QINGLUAN_TOWER, 1) - 65f) < 3f)
        assertTrue(abs(dps(BuildingType.QINGLUAN_TOWER, 15) - 380f) < 5f)
        assertTrue(abs(dps(BuildingType.LEI_DRUM, 15) - 340f) < 5f)
        assertTrue(abs(dps(BuildingType.XUANWU_CANNON, 15) - 295f) < 5f)
        assertTrue(abs(dps(BuildingType.HANYU_TOWER, 15) - 85f) < 3f)
        assertTrue(abs(dps(BuildingType.CHIZHANG_DING, 15) - 145f) < 4f)
        assertEquals(6.0f, GameConfig.buildingConfig(BuildingType.QINGLUAN_TOWER).rangeCells, 0.01f)
        assertEquals(6.5f, GameConfig.buildingConfig(BuildingType.XUANWU_CANNON).rangeCells, 0.01f)
        assertEquals(2.2f, GameConfig.buildingConfig(BuildingType.LEI_DRUM).splashCells, 0.01f)
        // 异兽面板
        val fox = GameConfig.beastConfig(BeastType.NINE_TAIL_FOX)
        assertEquals(85f, fox.baseHp, 0.1f); assertEquals(11f, fox.baseAtk, 0.1f)
        assertEquals(3.6f, fox.speedCells, 0.01f)
        val qilin = GameConfig.beastConfig(BeastType.QILIN)
        assertEquals(1100f, qilin.baseHp, 0.1f); assertEquals(45f, qilin.armor, 0.1f)
        assertEquals(2.0f, qilin.rangeCells, 0.01f)
        val zhulong = GameConfig.beastConfig(BeastType.ZHULONG)
        assertEquals(5.5f, zhulong.rangeCells, 0.01f)
        // 玄武盾 25%、祸斗公式、玄龟炮倍率、赤瘴叠层上限
        assertEquals(250f, CombatMath.xuanwuShieldAmount(1000f), 0.1f)
        assertEquals(6f * 22 + 0.15f * 1000, CombatMath.huodaoDamage(22f, false, 1000f), 0.1f)
        assertEquals((6f * 22 + 150f) * 2, CombatMath.huodaoDamage(22f, true, 1000f), 0.1f)
        assertEquals(1.35f, CombatMath.xuanwuCannonMul(0.5f, 0f), 0.01f)
        assertEquals(1.35f * 1.4f, CombatMath.xuanwuCannonMul(0.5f, 30f), 0.01f)
        assertEquals(0f, CombatMath.xuanwuCannonMul(2.1f, 0f), 0.01f)
        assertEquals(3, CombatMath.yongSoldierCount(15, 2))
        assertEquals(8f, CombatMath.yongReviveSec(15, 2), 0.01f)
    }

    @Test
    fun wave_budget_scaling_anticollapse() {
        // 基线锚点
        assertEquals(400f, DefenseConfig.hallBaselinePower(1), 0.1f)
        assertEquals(3440f, DefenseConfig.hallBaselinePower(5), 0.1f)
        assertEquals(11515f, DefenseConfig.hallBaselinePower(10), 0.1f)
        assertEquals(24340f, DefenseConfig.hallBaselinePower(15), 0.1f) // 公式值；文档锚点 25640 与公式冲突，以公式为准
        // 单位战力公式
        assertEquals(100f * 1.5f / 10 + 20f * 1.8f, DefenseConfig.unitPower(100f, 20f, 50f), 0.1f)
        // 缩放公式
        assertEquals(1f, DefenseConfig.enemyStatScale(1, 1), 0.001f)
        assertEquals(1f + 0.18f * 9 + 0.15f, DefenseConfig.enemyStatScale(10, 2), 0.001f)
        // 钳制 80%~125%：弱玩家不被碾压、强玩家不刷分
        val weak = rich() // 无塔（初始狐狸计入）
        weak.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        val base5 = DefenseConfig.hallBaselinePower(5)
        val effWeak = DefenseConfig.effectiveBasePower(weak)
        assertTrue(effWeak >= 0.80f * base5 - 0.1f)
        val strong = rich()
        strong.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        repeat(14) { i ->
            strong.buildings.add(
                com.shanhai.tribe.core.model.BuildingState(
                    uid = 2000 + i, type = BuildingType.QINGLUAN_TOWER, level = 15, gridX = i, gridY = 0
                )
            )
        }
        strong.beasts.forEach { it.count = 50; it.level = 15; it.stars = 5 }
        val effStrong = DefenseConfig.effectiveBasePower(strong)
        assertTrue(effStrong <= 1.25f * base5 + 0.1f)
        // 节日压力修正
        assertEquals(1.22f, DefenseConfig.WINTER_TOWER_INTERVAL_MUL, 0.001f)
        val dongzhi = DefenseConfig.FESTIVALS.first { it.id == "dongzhi" }
        val zhongyuan = DefenseConfig.FESTIVALS.first { it.id == "zhongyuan" }
        val chuxi = DefenseConfig.FESTIVALS.first { it.id == "chuxi" }
        assertEquals(0.82f, dongzhi.pressure, 0.001f)
        assertEquals(1.10f, zhongyuan.pressure, 0.001f)
        assertEquals(1.05f, chuxi.pressure, 0.001f)
    }

    @Test
    fun training_prequest_full_camp() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.BEAST_CAMP }.level = 1
        val cap = GameConfig.campCapacity(s)
        assertEquals(cap, GameConfig.trainingQueueCap(s))
        // 营塞满后仍可训练预队列（第二波）
        s.beast(BeastType.NINE_TAIL_FOX).count = cap
        assertTrue(EconomyEngine.canTrain(s, BeastType.NINE_TAIL_FOX))
        // 预队列塞满后拒绝
        repeat(cap) {
            s.trainingQueue.add(
                com.shanhai.tribe.core.model.TrainingItem(BeastType.NINE_TAIL_FOX, Long.MAX_VALUE / 2, 60_000L)
            )
        }
        assertFalse(EconomyEngine.canTrain(s, BeastType.NINE_TAIL_FOX))
    }

    @Test
    fun breakpoint_protection_limit_then_restart() {
        val s = rich()
        s.resources = Resources(jade = 1000, wood = 500, dew = 200, crystal = 100)
        // 前 3 次中断：暂停保留、重新排队、不重开
        repeat(3) { i ->
            s.defenseInProgressKey = 123
            val r = DefenseFlow.checkAbandonedDefense(s, seed = 1L)
            assertTrue(r != null)
            assertEquals(i + 1, s.defenseBreakpointsUsed)
            assertEquals(0, s.defenseInProgressKey)
            assertTrue(123 in s.pendingDefenseKeys)
            assertEquals(1000, s.resources.jade) // 资源未动
            s.pendingDefenseKeys.remove(123)
        }
        // 第 4 次：保护用尽，判负重开保留 20%（含仙晶）
        s.defenseInProgressKey = 123
        val r = DefenseFlow.checkAbandonedDefense(s, seed = 1L)!!
        assertEquals(200, r.restartState.resources.jade)
        assertEquals(20, r.restartState.resources.crystal)
        assertEquals(1, r.restartState.buildings.first { it.type == BuildingType.TOWN_HALL }.level)
    }

    @Test
    fun branch_switch_constants() {
        assertEquals(10_000, GameConfig.BRANCH_SWITCH_WOOD)
        assertEquals(12L * 3600_000L, GameConfig.BRANCH_SWITCH_COOLDOWN_MS)
    }
}
