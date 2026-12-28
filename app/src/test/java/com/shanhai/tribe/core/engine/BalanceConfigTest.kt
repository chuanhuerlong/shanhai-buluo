package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.SkillType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数值平衡抽查（v2.0 重构后口径）：
 * 资源/存储表、七塔面板、异兽人口护甲、容量/预队列/统御公式、
 * 升级进化双门控、青鸾 vs 九尾 TTK、训练人口校验与整队加速。
 */
class BalanceConfigTest {

    private var uid = 1
    private fun stateWith(vararg buildings: Pair<BuildingType, Int>): PlayerState {
        val s = PlayerState()
        s.resources = Resources(999_999, 999_999, 999_999)
        for ((type, level) in buildings) {
            s.buildings.add(BuildingState(uid++, type, level, gridX = 0, gridY = 0))
        }
        for (t in BeastType.entries) s.beast(t)
        return s
    }

    @Test
    fun all_buildings_max_level_15_and_cost_semantics() {
        for ((type, cfg) in GameConfig.BUILDINGS) {
            assertEquals("$type maxLevel", 15, cfg.maxLevel)
            assertEquals("$type cost size", 15, cfg.cost.size)
            assertEquals("$type timeSec size", 15, cfg.timeSec.size)
            assertEquals("$type hp size", 15, cfg.hp.size)
        }
        // cost[i]=达到 Lv.(i+1) 造价：建造=cost[0]，升 1→2=cost[1]
        assertEquals(Resources(0, 150, 0), EconomyEngine.buildCost(BuildingType.QINGLUAN_TOWER))
        assertEquals(Resources(0, 220, 0), EconomyEngine.upgradeCost(BuildingType.QINGLUAN_TOWER, 1)) // v2.0 平滑曲线 150×1.48
        assertEquals(Resources(180, 720, 0), EconomyEngine.upgradeCost(BuildingType.QINGLUAN_TOWER, 4)) // Lv.5 突破玉=主材25%
        assertEquals(Resources(9070, 36290, 0), EconomyEngine.upgradeCost(BuildingType.QINGLUAN_TOWER, 14))
        // 寒玉/灵韵主耗灵露，赤瘴专用表
        assertEquals(Resources(0, 0, 150), EconomyEngine.buildCost(BuildingType.HANYU_TOWER))
        assertEquals(Resources(0, 150, 0), EconomyEngine.buildCost(BuildingType.CHIZHANG_DING)) // v2.0 取消赤瘴额外玉税
        assertEquals(Resources(9070, 36290, 0), EconomyEngine.upgradeCost(BuildingType.CHIZHANG_DING, 14))
    }

    @Test
    fun resource_and_storage_tables_spot_check() {
        val spring = GameConfig.buildingConfig(BuildingType.DEW_SPRING)
        val mine = GameConfig.buildingConfig(BuildingType.JADE_MINE)
        // 产出 Lv.1/5/15（v5.0 采集锚点：露 8/36/240，玉 2/9/60）
        assertEquals(8, spring.producePerHour[0]); assertEquals(36, spring.producePerHour[4])
        assertEquals(240, spring.producePerHour[14])
        assertEquals(2, mine.producePerHour[0]); assertEquals(9, mine.producePerHour[4])
        assertEquals(60, mine.producePerHour[14])
        // 暂存上限 = 10 小时产量
        assertEquals(80, spring.bufferCap[0]); assertEquals(360, spring.bufferCap[4])
        assertEquals(2400, spring.bufferCap[14])
        assertEquals(20, mine.bufferCap[0]); assertEquals(600, mine.bufferCap[14])
        // 存储单座容量 Lv.1/5/15
        val dewStore = GameConfig.buildingConfig(BuildingType.DEW_STORAGE)
        val jadeStore = GameConfig.buildingConfig(BuildingType.JADE_STORAGE)
        assertEquals(1500, dewStore.storageCapEach[0]); assertEquals(12000, dewStore.storageCapEach[4])
        assertEquals(200000, dewStore.storageCapEach[14])
        assertEquals(400, jadeStore.storageCapEach[0]); assertEquals(60000, jadeStore.storageCapEach[14])
        // 资源建筑造价/耗时（v2.0 平滑）：Lv.1 木60/30s，Lv.5 木290+玉70/45min，Lv.15 木14510+玉3630/30h
        assertEquals(Resources(0, 60, 0), spring.cost[0]); assertEquals(30, spring.timeSec[0])
        assertEquals(Resources(70, 290, 0), spring.cost[4]); assertEquals(2700, spring.timeSec[4])
        assertEquals(Resources(3630, 14510, 0), spring.cost[14]); assertEquals(108000, spring.timeSec[14])
        // 存储造价基数 80：Lv.1 木80，Lv.5 木380+玉100，Lv.15 木19350+玉4840
        assertEquals(Resources(0, 80, 0), dewStore.cost[0])
        assertEquals(Resources(100, 380, 0), dewStore.cost[4])
        assertEquals(Resources(4840, 19350, 0), dewStore.cost[14])
    }

    @Test
    fun storage_cap_from_storage_buildings_not_hall() {
        val s = stateWith(BuildingType.TOWN_HALL to 15)
        assertEquals(Resources(400, 1500, 1500), GameConfig.storageCap(s))
        s.buildings.add(BuildingState(uid++, BuildingType.DEW_STORAGE, 5, gridX = 0, gridY = 0))
        s.buildings.add(BuildingState(uid++, BuildingType.DEW_STORAGE, 1, gridX = 0, gridY = 0))
        s.buildings.add(BuildingState(uid++, BuildingType.JADE_STORAGE, 0, gridX = 0, gridY = 0))
        val cap = GameConfig.storageCap(s)
        assertEquals(1500 + 12000 + 1500, cap.dew)
        assertEquals(400, cap.jade) // 建造中 level=0 不计
        // 数量上限（v5.0）：采集器每种 TH15=6、存储各 2、青鸾单类 5（塔总上限 22 另计）
        assertEquals(6, GameConfig.buildingMaxCount(BuildingType.DEW_SPRING, 15))
        assertEquals(1, GameConfig.buildingMaxCount(BuildingType.DEW_SPRING, 1))
        assertEquals(2, GameConfig.buildingMaxCount(BuildingType.DEW_STORAGE, 1))
        assertEquals(5, GameConfig.buildingMaxCount(BuildingType.QINGLUAN_TOWER, 15))
        assertEquals(22, GameConfig.towerTotalCap(15))
    }

    @Test
    fun seven_towers_spot_check() {
        fun cfg(t: BuildingType) = GameConfig.buildingConfig(t)
        // Lv.1 / Lv.15 HP 与攻击（v5.0：生命锚点×1.09 成长，DPS 锚点插值）
        assertEquals(1100, cfg(BuildingType.QINGLUAN_TOWER).hp[0])
        assertEquals(3676, cfg(BuildingType.QINGLUAN_TOWER).hp[14])
        assertEquals(36, cfg(BuildingType.QINGLUAN_TOWER).damage[0]) // DPS65/攻速1.8
        assertEquals(167, cfg(BuildingType.QINGLUAN_TOWER).damage[14]) // DPS300/1.8
        assertEquals(4177, cfg(BuildingType.LEI_DRUM).hp[14])
        assertEquals(306, cfg(BuildingType.LEI_DRUM).damage[14]) // DPS275/0.9
        assertEquals(4846, cfg(BuildingType.XUANWU_CANNON).hp[14])
        assertEquals(700, cfg(BuildingType.XUANWU_CANNON).damage[14]) // DPS245/0.35
        assertEquals(4010, cfg(BuildingType.HANYU_TOWER).hp[14])
        assertEquals(140, cfg(BuildingType.HANYU_TOWER).damage[14]) // DPS70×2s
        // 机关俑营：本体 HP 1600→5347，甲士 HP 380→1270（×1.09 成长）
        assertEquals(1600, cfg(BuildingType.YONG_CAMP).hp[0])
        assertEquals(5347, cfg(BuildingType.YONG_CAMP).hp[14])
        assertEquals(380, cfg(BuildingType.YONG_CAMP).summonHp[0])
        assertEquals(1270, cfg(BuildingType.YONG_CAMP).summonHp[14])
        assertEquals(112, cfg(BuildingType.YONG_CAMP).damage[14]) // DPS90×1.25
        assertEquals(4344, cfg(BuildingType.CHIZHANG_DING).hp[14])
        assertEquals(150, cfg(BuildingType.CHIZHANG_DING).damage[14]) // DPS120×1.25
        assertEquals(3676, cfg(BuildingType.LINGYUN_DISK).hp[14])
        // 对空规则（总案 5.1）
        assertTrue(cfg(BuildingType.QINGLUAN_TOWER).canHitAir)
        assertTrue(cfg(BuildingType.LEI_DRUM).canHitAir)
        assertTrue(cfg(BuildingType.HANYU_TOWER).canHitAir)
        assertFalse(cfg(BuildingType.XUANWU_CANNON).canHitAir)
        assertFalse(cfg(BuildingType.YONG_CAMP).canHitAir)
        assertFalse(cfg(BuildingType.CHIZHANG_DING).canHitAir)
        // 射程/溅射
        assertEquals(6f, cfg(BuildingType.QINGLUAN_TOWER).rangeCells, 0.001f)
        assertEquals(6.5f, cfg(BuildingType.XUANWU_CANNON).rangeCells, 0.001f)
        assertEquals(2.2f, cfg(BuildingType.LEI_DRUM).splashCells, 0.001f)
        assertEquals(2.8f, cfg(BuildingType.HANYU_TOWER).splashCells, 0.001f)
    }

    @Test
    fun beast_table_housing_armor_unlock() {
        fun cfg(t: BeastType) = GameConfig.beastConfig(t)
        assertEquals(10, GameConfig.BEASTS.size)
        // 人口 / 护甲 / 解锁（总案 4.1）
        val expect = mapOf(
            BeastType.NINE_TAIL_FOX to Triple(1, 0f, 1),
            BeastType.QIONGQI to Triple(2, 15f, 2),
            BeastType.TAOTIE to Triple(4, 35f, 3),
            BeastType.BAIZE to Triple(3, 10f, 4),
            BeastType.XUANWU to Triple(6, 60f, 5),
            BeastType.YINGLONG to Triple(4, 20f, 7),
            BeastType.ZHUQUE to Triple(4, 5f, 8),
            BeastType.HUODAO to Triple(3, 10f, 10),
            BeastType.ZHULONG to Triple(5, 5f, 11),
            BeastType.QILIN to Triple(8, 45f, 15)
        )
        for ((type, e) in expect) {
            assertEquals("$type housing", e.first, cfg(type).housingSpace)
            assertEquals("$type armor", e.second, cfg(type).armor, 0.001f)
            assertEquals("$type unlock", e.third, cfg(type).unlockNestLevel)
        }
        assertTrue(cfg(BeastType.TAOTIE).isHeavy)
        assertTrue(cfg(BeastType.XUANWU).isHeavy)
        assertTrue(cfg(BeastType.QILIN).isHeavy)
        assertFalse(cfg(BeastType.YINGLONG).isHeavy)
        // 技能百分比口径与新技能类型
        assertEquals(0.25f, cfg(BeastType.NINE_TAIL_FOX).skillParam, 0.001f)
        assertEquals(0.25f, cfg(BeastType.XUANWU).skillParam, 0.001f)
        assertEquals(0.12f, cfg(BeastType.YINGLONG).skillParam, 0.001f)
        assertEquals(0.22f, cfg(BeastType.ZHUQUE).skillParam, 0.001f)
        assertEquals(6.0f, cfg(BeastType.HUODAO).skillParam, 0.001f)
        assertEquals(SkillType.SELF_DESTRUCT, cfg(BeastType.HUODAO).skill)
        assertEquals(SkillType.HOLY, cfg(BeastType.QILIN).skill)
        // 异兽巢解锁表与配置一致
        val nest = GameConfig.buildingConfig(BuildingType.BEAST_NEST)
        assertEquals(listOf(BeastType.BAIZE), nest.unlockBeasts[3])
        assertEquals(listOf(BeastType.HUODAO), nest.unlockBeasts[9])
        assertEquals(listOf(BeastType.QILIN), nest.unlockBeasts[14])
    }

    @Test
    fun capacity_queue_command_formulas() {
        val s = stateWith(
            BuildingType.TOWN_HALL to 15, BuildingType.BEAST_NEST to 15,
            BuildingType.BEAST_CAMP to 15, BuildingType.ALTAR to 15
        )
        assertEquals(290, GameConfig.campCapacity(s)) // v5.0 军营人口大殿表 TH15
        assertEquals(290, GameConfig.trainingQueueCap(s)) // 预队列=军营人口上限
        assertEquals(64, GameConfig.commandCap(s))
        // v5.0 训练时长：九尾人口1、巢15级 12×1×0.8=9.6s
        assertEquals(9.6, EconomyEngine.trainSeconds(s, BeastType.NINE_TAIL_FOX), 0.001)
        val s1 = stateWith(
            BuildingType.TOWN_HALL to 1, BuildingType.BEAST_NEST to 1,
            BuildingType.BEAST_CAMP to 1, BuildingType.ALTAR to 1
        )
        assertEquals(20, GameConfig.campCapacity(s1)) // TH1 军营人口 20
        assertEquals(20, GameConfig.trainingQueueCap(s1))
        assertEquals(8, GameConfig.commandCap(s1))
        assertEquals(12.0, EconomyEngine.trainSeconds(s1, BeastType.NINE_TAIL_FOX), 0.001)
        // 无兽营预队列上限为 0
        assertEquals(0, GameConfig.trainingQueueCap(stateWith(BuildingType.TOWN_HALL to 1)))
        // 人口占用 vs 只数
        s.beast(BeastType.XUANWU).count = 2
        s.beast(BeastType.NINE_TAIL_FOX).count = 3
        assertEquals(2 * 6 + 3, GameConfig.campBeastTotal(s))
        assertEquals(5, GameConfig.campBeastCount(s))
    }

    @Test
    fun beast_upgrade_evolution_gating_and_costs() {
        // 升级公式抽查（总案 3.3）
        assertEquals(Resources(0, 0, 150), GameConfig.beastUpgradeCost(1))
        assertEquals(Resources(0, 0, 5000), GameConfig.beastUpgradeCost(9))
        assertEquals(900, GameConfig.beastUpgradeTimeSec(1))
        assertEquals(38655, GameConfig.beastUpgradeTimeSec(9))
        assertEquals(Resources(450, 800, 1200), GameConfig.evolutionCost(1))
        assertEquals(Resources(18000, 36000, 48000), GameConfig.evolutionCost(4))
        assertEquals(14400, GameConfig.evolutionTimeSec(1))
        assertEquals(172800, GameConfig.evolutionTimeSec(4))
        // v5.0 星级不再卡等级上限（最高等级=大殿等级）
        assertEquals(15, GameConfig.starLevelCap(1)); assertEquals(15, GameConfig.starLevelCap(5))

        val s = stateWith(
            BuildingType.TOWN_HALL to 5, BuildingType.ALTAR to 1,
            BuildingType.BEAST_NEST to 1, BuildingType.BEAST_CAMP to 1
        )
        val fox = s.beast(BeastType.NINE_TAIL_FOX)
        fox.level = 4
        assertFalse("升灵台 Lv.1 上限 Lv.1", EconomyEngine.canUpgradeBeast(s, BeastType.NINE_TAIL_FOX))
        // 进化不再要求满级，但升灵台需 Lv.3
        assertFalse(EconomyEngine.canEvolve(s, BeastType.NINE_TAIL_FOX))
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 3
        fox.level = 2
        assertTrue("未满级可进化", EconomyEngine.canEvolve(s, BeastType.NINE_TAIL_FOX))
        assertTrue(EconomyEngine.evolve(s, BeastType.NINE_TAIL_FOX, 1000L))
        assertTrue(fox.evolving)
        assertEquals(1, fox.stars) // 计时完成前不升星
        EconomyEngine.tick(s, 1000L + fox.upgradeDurationMs + 1)
        assertEquals(2, fox.stars)
        assertEquals(2, fox.level) // 等级不重置
        assertFalse(fox.evolving)
        // 升灵台科技
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        assertEquals(1.05f, GameConfig.altarTechHpBonus(s), 0.001f)
        assertEquals(1f, GameConfig.splashDamageTakenMul(s), 0.001f)
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 15
        assertEquals(0.85f, GameConfig.splashDamageTakenMul(s), 0.001f)
        // v5.0 麒麟限带看大殿：TH5=1，TH15=2
        assertEquals(1, GameConfig.maxQilin(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15
        assertEquals(2, GameConfig.maxQilin(s))
    }

    @Test
    fun qingluan_vs_fox_ttk_four_stages() {
        val tower = GameConfig.buildingConfig(BuildingType.QINGLUAN_TOWER)
        val fox = GameConfig.beastConfig(BeastType.NINE_TAIL_FOX)
        // 四阶段：塔 Lv.1/5/10/15 vs 九尾 Lv.1/1★、Lv.5/2★、Lv.8/3★、Lv.10/5★
        // TTK = HP / (单发/攻间隔)，九尾护甲 0 无减伤（不含连珠羽/追风诀期望加成）
        val stages = listOf(
            Triple(1, 1, 1), Triple(5, 5, 2), Triple(10, 8, 3), Triple(15, 10, 5)
        )
        for ((towerLv, foxLv, foxStars) in stages) {
            val dps = tower.damage[towerLv - 1] / tower.atkInterval
            val ttk = fox.hp(foxLv, foxStars) / dps
            assertTrue("塔Lv$towerLv TTK=$ttk 应在 0.7~2.2s", ttk in 0.7f..2.2f) // v5.0 面板（成长1.09/1.14）
        }
    }

    @Test
    fun training_population_and_qilin_limit() {
        val s = stateWith(
            BuildingType.TOWN_HALL to 15, BuildingType.BEAST_NEST to 15,
            BuildingType.BEAST_CAMP to 1, BuildingType.ALTAR to 1
        )
        // v5.0 军营人口 TH15=290：预队列上限 290，玄武 6 人口可连续训练
        assertTrue(EconomyEngine.canTrain(s, BeastType.XUANWU))
        assertTrue(EconomyEngine.startTrain(s, BeastType.XUANWU, 0L))
        assertEquals(6, GameConfig.trainingQueuePopulation(s))
        assertTrue(EconomyEngine.canTrain(s, BeastType.XUANWU))
        // 麒麟限带：TH15 限带 2，营中已有 2 只则不可再训
        s.trainingQueue.clear()
        s.beast(BeastType.QILIN).count = 2
        assertFalse(EconomyEngine.canTrain(s, BeastType.QILIN))
        s.beast(BeastType.QILIN).count = 1
        assertTrue("TH15 限带 2", EconomyEngine.canTrain(s, BeastType.QILIN))
        // 训练耗时 v5.0 公式：九尾人口1、巢15级 12×0.8=9.6s
        s.beast(BeastType.QILIN).count = 0
        assertTrue(EconomyEngine.startTrain(s, BeastType.NINE_TAIL_FOX, 0L))
        assertEquals(9600L, s.trainingQueue.last().durationMs)
    }

    @Test
    fun accelerate_training_whole_queue_fix9() {
        val s = stateWith(
            BuildingType.TOWN_HALL to 1, BuildingType.BEAST_NEST to 2,
            BuildingType.BEAST_CAMP to 5, BuildingType.ALTAR to 1
        )
        // fix12：加速收整队训练耗材（灵露）×10，stateWith 资源充足
        val now = 1_000_000L
        assertTrue(EconomyEngine.startTrainBatch(
            s, listOf(BeastType.NINE_TAIL_FOX, BeastType.QIONGQI, BeastType.NINE_TAIL_FOX), now))
        // 顺序训练链式顺延（v5.0：巢 Lv.2 系数 0.98，九尾人口1=11760ms / 穷奇人口2=23520ms）
        assertEquals(now + 11_760, s.trainingQueue[0].finishAt)
        assertEquals(now + 11_760 + 23_520, s.trainingQueue[1].finishAt)
        assertEquals(now + 11_760 + 23_520 + 11_760, s.trainingQueue[2].finishAt)
        // fix9：加速整个队列立即完成，全部入营
        val foxBefore = s.beast(BeastType.NINE_TAIL_FOX).count
        val qiongBefore = s.beast(BeastType.QIONGQI).count
        assertTrue(EconomyEngine.accelerateTraining(s, 0, now))
        assertEquals(foxBefore + 2, s.beast(BeastType.NINE_TAIL_FOX).count)
        assertEquals(qiongBefore + 1, s.beast(BeastType.QIONGQI).count)
        assertEquals(0, s.trainingQueue.size)
    }

    @Test
    fun loot_and_shield_rules() {
        val s = stateWith(BuildingType.DEW_SPRING to 15, BuildingType.DEW_STORAGE to 15)
        s.resources = Resources(0, 0, 100_000)
        s.producerStored = Resources(0, 0, 7000)
        // v2.0 Lv.11~15 每级+2%：单座 Lv.15 保护 10%（三座合计封顶 30%）
        assertEquals(0.10f, GameConfig.lootProtection(s), 0.001f)
        // 暂存 50% + 存储 15%×0.9，未超单场上限（容量 201500 的 20%）
        assertEquals(3500 + 13_500, GameConfig.lootable(s).dew)
        // 护盾阶梯
        val now = 5_000_000L
        assertEquals(0, GameConfig.applyDefenseShield(s, 0.2f, 0.4f, now))
        assertFalse(GameConfig.isShielded(s, now))
        assertEquals(8, GameConfig.applyDefenseShield(s, 0.3f, 0f, now))
        assertTrue(GameConfig.isShielded(s, now + 7 * 3600_000L))
        assertEquals(14, GameConfig.applyDefenseShield(s, 0f, 1f, now))
        assertEquals(now + 14 * 3600_000L, s.shieldUntilAt)
    }

    @Test
    fun production_continues_during_upgrade() {
        val s = stateWith(BuildingType.DEW_SPRING to 5)
        val spring = s.buildings.first()
        spring.buildStartAt = 1000L
        spring.buildDurationMs = 3600_000L
        // 升级中照常按已完成等级（v5.0 Lv.5=36/时）产出
        assertEquals(36, EconomyEngine.productionPerHour(s).dew)
        spring.level = 0
        assertEquals(0, EconomyEngine.productionPerHour(s).dew)
    }
}
