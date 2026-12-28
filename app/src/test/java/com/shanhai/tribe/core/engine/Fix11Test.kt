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
        it.resources = Resources(jade = 10_000_000, wood = 10_000_000, dew = 10_000_000)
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
    fun accelerate_multiplier_constant() {
        // fix12 删仙晶：加速统一收对应耗材×10（细则见 Fix12Test）
        assertEquals(10, GameConfig.ACCEL_COST_MULTIPLIER)
        assertEquals(Resources.ZERO, GameConfig.resourceLoot(BuildingType.JADE_MINE, 1)
            .copy(jade = 0, wood = 0, dew = 0))
    }

    @Test
    fun production_anchors() {
        fun prod(type: BuildingType, lv: Int) =
            GameConfig.buildingConfig(type).producePerHour[lv - 1]
        // v5.0 采集锚点：木 10/45/138/300，露 8/36/110/240，玉 2/9/28/60
        assertEquals(10, prod(BuildingType.WOOD_LODGE, 1))
        assertEquals(45, prod(BuildingType.WOOD_LODGE, 5))
        assertEquals(110, prod(BuildingType.DEW_SPRING, 10))
        assertEquals(300, prod(BuildingType.WOOD_LODGE, 15))
        assertEquals(2, prod(BuildingType.JADE_MINE, 1))
        assertEquals(9, prod(BuildingType.JADE_MINE, 5))
        assertEquals(28, prod(BuildingType.JADE_MINE, 10))
        assertEquals(60, prod(BuildingType.JADE_MINE, 15))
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
            for ((i, c) in cfg.cost.withIndex()) {
                val main = maxOf(c.jade, c.wood, c.dew)
                // v5.0 大殿 1→2 固定 1400 木高于 2→3 曲线值，单调性在该节点例外
                if (!(type == BuildingType.TOWN_HALL && i == 2)) {
                    assertTrue("$type cost monotonic", main > prev)
                }
                prev = main
            }
            for (i in 1 until cfg.timeSec.size) {
                // v5.0 城墙全等级 0 秒瞬时，其余耗时单调递增
                if (type == BuildingType.WALL) assertEquals(0, cfg.timeSec[i])
                // v5.0 大殿 1→2 固定 10 分钟高于 2→3 曲线值，例外
                else if (!(type == BuildingType.TOWN_HALL && i == 2)) {
                    assertTrue("$type time monotonic", cfg.timeSec[i] > cfg.timeSec[i - 1])
                }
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
        // 兽潮奖励系数（v5.0）木1.80/露0.90/玉0.15，失败未毁 35%
        val r = DefenseConfig.waveReward(1000f)
        assertEquals(1800, r.wood); assertEquals(900, r.dew); assertEquals(150, r.jade)
        val rf = DefenseConfig.waveFailReward(1000f)
        assertEquals(630, rf.wood); assertEquals(315, rf.dew); assertEquals(52, rf.jade)
        // 战役掠夺 = 小时产出×8，大殿 +40%
        assertEquals(8f, GameConfig.BATTLE_RESOURCE_HOURS, 0.001f)
        assertEquals(0.4f, GameConfig.BATTLE_HALL_LOOT_BONUS, 0.001f)
        assertEquals(10 * 8, GameConfig.resourceLoot(BuildingType.WOOD_LODGE, 1).wood) // v5.0 木采集 Lv.1=10/时
        // 每日任务全完成（v5.0）：木800×TH/露500×TH/玉50×TH，TH4 合计 3200/2000/200
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 4
        assertEquals(Resources(200, 3200, 2000), GameConfig.dailyRewardTotal(s))
        s.dailyTaskIds = GameConfig.todayTaskIds(0L).toMutableList()
        var sum = Resources.ZERO
        for (id in s.dailyTaskIds) sum += GameConfig.dailyReward(s, GameConfig.dailyTask(id))
        assertEquals(GameConfig.dailyRewardTotal(s), sum)
    }

    @Test
    fun tower_beast_panels() {
        fun dps(type: BuildingType, lv: Int): Float {
            val cfg = GameConfig.buildingConfig(type)
            return cfg.damage[lv - 1] / cfg.atkInterval
        }
        assertTrue(abs(dps(BuildingType.QINGLUAN_TOWER, 1) - 65f) < 3f)
        // v5.0 Lv.15 DPS 锚点：青鸾300/雷鼓275/玄龟245/寒玉70/赤瘴120
        assertTrue(abs(dps(BuildingType.QINGLUAN_TOWER, 15) - 300f) < 5f)
        assertTrue(abs(dps(BuildingType.LEI_DRUM, 15) - 275f) < 5f)
        assertTrue(abs(dps(BuildingType.XUANWU_CANNON, 15) - 245f) < 5f)
        assertTrue(abs(dps(BuildingType.HANYU_TOWER, 15) - 70f) < 3f)
        assertTrue(abs(dps(BuildingType.CHIZHANG_DING, 15) - 120f) < 4f)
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
        assertEquals(6f * 22 + 0.08f * 1000, CombatMath.huodaoDamage(22f, false, 1000f), 0.1f)
        assertEquals((6f * 22 + 80f) * 1.5f, CombatMath.huodaoDamage(22f, true, 1000f), 0.1f)
        assertEquals(1.35f, CombatMath.xuanwuCannonMul(0.5f, 0f), 0.01f)
        assertEquals(1.35f * 1.4f, CombatMath.xuanwuCannonMul(0.5f, 30f), 0.01f)
        assertEquals(0f, CombatMath.xuanwuCannonMul(2.1f, 0f), 0.01f)
        assertEquals(3, CombatMath.yongSoldierCount(15, 2))
        assertEquals(8f, CombatMath.yongReviveSec(15, 2), 0.01f)
    }

    @Test
    fun wave_budget_scaling_anticollapse() {
        // 基线锚点
        // v5.0 P_base=550+620(TH-1)+210(TH-1)²
        assertEquals(550f, DefenseConfig.hallBaselinePower(1), 0.1f)
        assertEquals(6390f, DefenseConfig.hallBaselinePower(5), 0.1f)
        assertEquals(23140f, DefenseConfig.hallBaselinePower(10), 0.1f)
        assertEquals(50390f, DefenseConfig.hallBaselinePower(15), 0.1f)
        // 单位战力公式
        assertEquals(100f * 1.5f / 10 + 20f * 1.8f, DefenseConfig.unitPower(100f, 20f, 50f), 0.1f)
        // 缩放公式
        assertEquals(1f, DefenseConfig.enemyStatScale(1, 1), 0.001f)
        assertEquals(1f + 0.18f * 9 + 0.15f, DefenseConfig.enemyStatScale(10, 2), 0.001f)
        // 钳制 0.95~1.35（v5.0 高压）
        val weak = rich() // 无塔（初始狐狸计入）
        weak.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        val base5 = DefenseConfig.hallBaselinePower(5)
        val effWeak = DefenseConfig.effectiveBasePower(weak)
        assertTrue(effWeak >= 0.95f * base5 - 0.1f)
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
        assertTrue(effStrong <= 1.35f * base5 + 0.1f)
        // 节日压力修正
        assertEquals(1.25f, DefenseConfig.WINTER_TOWER_INTERVAL_MUL, 0.001f) // v5.0 冬至间隔×1.25
        val dongzhi = DefenseConfig.FESTIVALS.first { it.id == "dongzhi" }
        val zhongyuan = DefenseConfig.FESTIVALS.first { it.id == "zhongyuan" }
        val chuxi = DefenseConfig.FESTIVALS.first { it.id == "chuxi" }
        assertEquals(0.95f, dongzhi.pressure, 0.001f)
        assertEquals(1.25f, zhongyuan.pressure, 0.001f)
        assertEquals(1.20f, chuxi.pressure, 0.001f)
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
        s.resources = Resources(jade = 1000, wood = 500, dew = 200)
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
        // 第 4 次：保护用尽，判负重开保留 20%
        s.defenseInProgressKey = 123
        val r = DefenseFlow.checkAbandonedDefense(s, seed = 1L)!!
        assertEquals(200, r.restartState.resources.jade)
        assertEquals(100, r.restartState.resources.wood)
        assertEquals(40, r.restartState.resources.dew)
        assertEquals(1, r.restartState.buildings.first { it.type == BuildingType.TOWN_HALL }.level)
    }

    @Test
    fun branch_switch_constants() {
        assertEquals(3_000, GameConfig.BRANCH_SWITCH_WOOD) // v5.0
        assertEquals(12L * 3600_000L, GameConfig.BRANCH_SWITCH_COOLDOWN_MS)
    }
}
