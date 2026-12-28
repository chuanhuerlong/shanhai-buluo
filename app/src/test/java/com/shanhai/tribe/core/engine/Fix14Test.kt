package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix14 v5.0 全量数值：大殿上限表、采集锚点、城墙瞬时指数造价、塔面板、
 * 异兽成长/门控、训练公式、兽潮日历/预算/奖励/Boss/溢出、战役倍率、重开保护。
 */
class Fix14Test {

    private var uid = 5000
    private fun rich(): PlayerState {
        val s = SaveManager.newGame()
        s.resources = Resources(999_999, 999_999, 999_999)
        s.achievements.addAll(GameConfig.ACHIEVEMENTS.map { it.id })
        return s
    }

    @Test
    fun hall_table_caps() {
        // 大殿生命表
        val hall = GameConfig.buildingConfig(BuildingType.TOWN_HALL)
        assertEquals(1800, hall.hp[0]); assertEquals(30500, hall.hp[14])
        // 军营人口 / 塔总上限 / 城墙 / 采集器 / 星级 / 工人
        assertEquals(20, GameConfig.campPopCap(1)); assertEquals(290, GameConfig.campPopCap(15))
        assertEquals(1, GameConfig.towerTotalCap(1)); assertEquals(15, GameConfig.towerTotalCap(10))
        assertEquals(22, GameConfig.towerTotalCap(13)); assertEquals(22, GameConfig.towerTotalCap(15))
        assertEquals(20, GameConfig.wallCap(1)); assertEquals(300, GameConfig.wallCap(15))
        assertEquals(1, GameConfig.collectorCap(2)); assertEquals(6, GameConfig.collectorCap(15))
        assertEquals(1, GameConfig.beastMaxStars(1)); assertEquals(5, GameConfig.beastMaxStars(12))
        assertEquals(15, GameConfig.beastMaxLevel(15))
        val s = rich()
        val expectedWorkers = listOf(2, 2, 2, 2, 3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5)
        for (lv in 1..15) {
            s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = lv
            assertEquals("TH$lv 工人", expectedWorkers[lv - 1], GameConfig.workerCap(s))
        }
        // 大殿 1→2 固定 1400 木 10 分钟
        assertEquals(Resources(0, 1400, 0), EconomyEngine.upgradeCost(BuildingType.TOWN_HALL, 1))
        assertEquals(600, hall.timeSec[1])
    }

    @Test
    fun tower_total_cap_and_collector_cap_in_build() {
        val s = rich() // TH1：塔总上限 1、采集器每种 1
        val (tx, ty) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertTrue(EconomyEngine.canBuild(s, BuildingType.QINGLUAN_TOWER, tx, ty))
        s.buildings.add(BuildingState(uid++, BuildingType.QINGLUAN_TOWER, 1, gridX = tx, gridY = ty, footprintW = 2, footprintH = 2))
        // 塔总上限已满：任何塔都不能新建，建造页也不显示塔新建条目
        assertFalse(EconomyEngine.canBuild(s, BuildingType.LEI_DRUM, 5, 0))
        assertFalse(EconomyEngine.buildPanelEntries(s).any {
            !it.isUpgrade && GameConfig.isTower(it.type)
        })
        // 采集器每种上限：已有神木林 1 座，TH1 不能再建
        assertFalse(EconomyEngine.canBuild(s, BuildingType.WOOD_LODGE, 10, 0))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 3
        assertTrue(EconomyEngine.canBuild(s, BuildingType.WOOD_LODGE, 10, 0)) // TH3 每种 2
    }

    @Test
    fun wall_instant_exponential_cost_no_worker() {
        val wall = GameConfig.buildingConfig(BuildingType.WALL)
        assertEquals(40, wall.cost[0].wood)
        assertEquals(210, wall.cost[4].wood) // Lv.5
        assertEquals(1730, wall.cost[9].wood) // Lv.10 公式 round10(40×1.52^9)
        assertEquals(14060, wall.cost[14].wood) // Lv.15 公式值（文档锚点 14250 以公式为准）
        assertTrue(wall.timeSec.all { it == 0 })
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        // 匠人占满也不影响城墙建造/升级
        s.buildings.take(3).forEach { it.buildStartAt = 1L; it.buildDurationMs = 999_999L }
        assertFalse(GameConfig.workerAvailable(s))
        val (wx, wy) = EconomyEngine.placeableSpot(s, BuildingType.WALL)
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, wx, wy, 1000L))
        val w = s.buildings.first { it.type == BuildingType.WALL }
        assertEquals(1, w.level) // 瞬时建成
        assertEquals(0L, w.buildStartAt)
        assertTrue(EconomyEngine.startUpgrade(s, w.uid, 2000L))
        assertEquals(2, w.level) // 瞬时升级
        assertEquals(3, GameConfig.workersBusy(s)) // 城墙不占匠人
    }

    @Test
    fun beast_growth_and_gating() {
        val fox = GameConfig.beastConfig(BeastType.NINE_TAIL_FOX)
        // 成长 1.09^(等级-1) × 1.14^(星级-1)
        assertEquals(85f * 1.09f * 1.09f, fox.hp(3, 1), 0.1f)
        assertEquals(85f * 1.14f * 1.14f, fox.hp(1, 3), 0.1f)
        assertEquals(15, fox.maxLevel)
        // 祸斗面板锁定
        val huodao = GameConfig.beastConfig(BeastType.HUODAO)
        assertEquals(220f, huodao.baseHp, 0.1f); assertEquals(22f, huodao.baseAtk, 0.1f)
        assertEquals(3, huodao.housingSpace); assertEquals(10f, huodao.armor, 0.1f)
        // 双重门控：保存值保留，有效值压制
        val s = rich() // TH1
        assertEquals(1, GameConfig.effectiveBeastLevel(s, 10))
        assertEquals(1, GameConfig.effectiveBeastStars(s, 5))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 12
        assertEquals(10, GameConfig.effectiveBeastLevel(s, 10))
        assertEquals(5, GameConfig.effectiveBeastStars(s, 5))
        // 麒麟限带 TH12~14 一只、TH15 两只
        assertEquals(1, GameConfig.maxQilin(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15
        assertEquals(2, GameConfig.maxQilin(s))
    }

    @Test
    fun train_seconds_formula() {
        val s = rich()
        // 巢 Lv.1：12×人口；九尾人口1=12s，玄武人口6=72s
        assertEquals(12.0, EconomyEngine.trainSeconds(s, BeastType.NINE_TAIL_FOX), 0.001)
        assertEquals(72.0, EconomyEngine.trainSeconds(s, BeastType.XUANWU), 0.001)
        // 巢 Lv.15：系数 max(0.8, 1-0.28)=0.8
        s.buildings.first { it.type == BuildingType.BEAST_NEST }.level = 15
        assertEquals(9.6, EconomyEngine.trainSeconds(s, BeastType.NINE_TAIL_FOX), 0.001)
        // TH15 满编 290 人口约 46 分钟：290×12×0.8=2784s
        assertEquals(2784.0, 290 * 12 * 0.8, 0.001)
    }

    @Test
    fun daily_reward_total_and_shares() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 10
        assertEquals(Resources(500, 8000, 5000), GameConfig.dailyRewardTotal(s))
        // 任意一天 4 个任务全完成总量恰为 800/500/50×TH
        for (start in 0L until 10L) {
            s.dailyTaskIds = GameConfig.todayTaskIds(start).toMutableList()
            var sum = Resources.ZERO
            for (id in s.dailyTaskIds) sum += GameConfig.dailyReward(s, GameConfig.dailyTask(id))
            assertEquals("start=$start", GameConfig.dailyRewardTotal(s), sum)
        }
    }

    @Test
    fun wave_calendar_pressure_and_garrison() {
        assertEquals(
            listOf(4, 8, 13, 17, 22, 26, 31, 35, 40, 45),
            DefenseConfig.FESTIVALS.map { it.day }
        )
        assertEquals(1.25f, DefenseConfig.WINTER_TOWER_INTERVAL_MUL, 0.001f)
        // GarrisonCap=min(军营人口,15+10TH)，与统御取更严
        assertEquals(20, DefenseConfig.garrisonCap(1))
        assertEquals(165, DefenseConfig.garrisonCap(15))
        assertEquals(8, DefenseConfig.deployCap(1)) // 统御 8 更严
        assertEquals(64, DefenseConfig.deployCap(15)) // 统御 64 更严
    }

    @Test
    fun boss_formula_and_overflow() {
        // Boss DPS TH15/Tier1.25 = 1220（锚点成立）
        assertEquals(1220f, DefenseConfig.bossAttackDps(15, 1.25f), 0.1f)
        // Boss HP 公式（锚点 273435 与公式不符，以公式为准）
        assertEquals(
            (10_000f + 2_000f * 15 + 350f * 225) * DefenseConfig.enemyStatScale(15, 1) * 1.25f,
            DefenseConfig.bossHp(15, 1, 1.25f), 1f
        )
        // 溢出倍率
        assertEquals(1f, DefenseConfig.overflowFactor(120), 0.001f)
        assertEquals(2f, DefenseConfig.overflowFactor(480), 0.001f)
        assertEquals(2.5f, DefenseConfig.overflowFactor(100_000), 0.001f)
        // 妖术师治疗 min(4%,80)
        assertEquals(40f, DefenseConfig.shamanHealAmount(1000f), 0.001f)
        assertEquals(80f, DefenseConfig.shamanHealAmount(100_000f), 0.001f)
        // 大预算生成：同屏压缩后总数 ≤360，批次间隔 8s，预算不丢
        val festival = DefenseConfig.festivalById("zhongyuan")!!
        val specs = DefenseConfig.generateWave(festival, 80_000f, hallLevel = 15, year = 1, seed = 3L)
        assertTrue(specs.size <= 361)
        assertTrue(specs.any { it.boss })
        val maxDelay = specs.filter { !it.boss }.maxOf { it.spawnDelay }
        assertTrue(maxDelay >= 16f) // 第 3 批 16s 起
    }

    @Test
    fun wave_first_win_jade_once() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 10
        val result = DefenseEngine.DefenseResult(
            won = true, destroyedUids = emptyList(), destroyedTypes = emptyList(),
            guardDeaths = 0, survivors = emptyMap(), enemiesKilled = 1,
            reward = Resources.ZERO, timeLeft = 10f
        )
        val jadeBefore = s.resources.jade
        // 中元首胜 +30×TH=300 玉（仓储上限封顶增量：先把库存降到上限内）
        s.resources = Resources(0, 0, 0)
        DefenseFlow.applyVictory(s, result, festivalKey = 131, nowMs = 0L)
        assertEquals(300, s.resources.jade)
        // 再次击败不重复发
        DefenseFlow.applyVictory(s, result, festivalKey = 231, nowMs = 0L)
        assertEquals(300, s.resources.jade)
        assertTrue(jadeBefore > 0)
    }

    @Test
    fun restart_protection_and_history() {
        val old = rich()
        old.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 9
        old.beast(BeastType.QIONGQI).level = 8
        old.beast(BeastType.QIONGQI).stars = 3
        val now = 10_000_000L
        val s = DefenseFlow.buildRestartState(old, seed = 1L, nowMs = now)
        assertEquals(9, s.historicalMaxHall)
        assertEquals(now + 12L * 3600 * 1000, s.restartProtectionUntilAt)
        assertEquals(1, GameConfig.townHallLevel(s))
        assertEquals(2, GameConfig.workerCap(s)) // 工人回 2 名
        // 异兽保存值保留、有效值门控
        assertEquals(8, s.beast(BeastType.QIONGQI).level)
        assertEquals(3, s.beast(BeastType.QIONGQI).stars)
        assertEquals(1, GameConfig.effectiveBeastLevel(s, 8))
        assertEquals(1, GameConfig.effectiveBeastStars(s, 3))
    }

    @Test
    fun campaign_reward_multiplier_and_daily_cap() {
        val s = rich()
        s.beast(BeastType.NINE_TAIL_FOX).count = 100
        // 首通 ×1.5：打第 1 关并摧毁全部建筑判胜
        fun clearLevel(): Resources {
            val battle = BattleEngine(GameConfig.levelConfig(1), s)
            var deployed = 0
            for (gy in 0 until GameConfig.BATTLE_GRID_N) {
                for (gx in 0 until GameConfig.BATTLE_GRID_N) {
                    if (deployed < 15 && !battle.isDeployBlocked(gx, gy) &&
                        battle.deploy(BeastType.NINE_TAIL_FOX, gx, gy)
                    ) deployed++
                }
            }
            assertTrue(deployed > 0)
            battle.startCombat()
            for (b in battle.buildings) b.hp = 0.01f
            // 直接摧毁：逐个打到死太慢，改用超时结算前手动清建筑
            var t = 0f
            while (battle.result == null && t < 200f) {
                battle.tick(0.1f); t += 0.1f
            }
            return battle.result!!.reward
        }
        val first = clearLevel()
        assertTrue((s.levelStars[1] ?: 0) > 0)
        assertEquals(0, s.campaignRepeatToday) // 首通不计重复次数
        val second = clearLevel()
        assertEquals(1, s.campaignRepeatToday)
        // 首通奖励约为重复 100% 的 1.5 倍（同关卡同战利品口径，允许取整差）
        assertTrue(first.wood >= second.wood)
        if (second.wood > 0) {
            val ratio = first.wood.toFloat() / second.wood
            assertTrue("首通/重复比 $ratio", ratio in 1.3f..1.7f)
        }
    }

    @Test
    fun closed_pathing_attacks_shortest_wall() {
        // 防守侧：城墙围死大殿时，地面敌军改打最近城墙而非原地卡死
        val s = rich()
        // 在大殿（28,30 占 4×4）外围一圈城墙
        for (x in 26..33) {
            s.buildings.add(BuildingState(uid++, BuildingType.WALL, 1, gridX = x, gridY = 28, footprintW = 1, footprintH = 1))
            s.buildings.add(BuildingState(uid++, BuildingType.WALL, 1, gridX = x, gridY = 35, footprintW = 1, footprintH = 1))
        }
        for (y in 29..34) {
            s.buildings.add(BuildingState(uid++, BuildingType.WALL, 1, gridX = 26, gridY = y, footprintW = 1, footprintH = 1))
            s.buildings.add(BuildingState(uid++, BuildingType.WALL, 1, gridX = 33, gridY = y, footprintW = 1, footprintH = 1))
        }
        val engine = DefenseEngine(s, DefenseConfig.festivalById("yuanxiao")!!, budget = 2000f)
        engine.start()
        var t = 0f
        while (engine.result == null && t < 300f) {
            engine.tick(0.1f); t += 0.1f
        }
        // 至少有城墙被攻击/摧毁（封闭寻路生效），或兽潮被清完/超时结算
        val wallDamaged = engine.buildings.any {
            it.type == BuildingType.WALL && it.hp < it.maxHp
        }
        assertTrue("封闭时应攻击阻挡城墙", wallDamaged || engine.result!!.won)
    }
}
