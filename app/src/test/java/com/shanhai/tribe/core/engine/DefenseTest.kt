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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 防守模式核心逻辑：农历日历、压力系数、预算钳制、统御值、重开折算、大殿判定 */
class DefenseTest {

    private fun baseState(): PlayerState = SaveManager.newGame()

    // ---------------- 45 天日历与节日排期 ----------------

    @Test
    fun calendar_festival_schedule() {
        assertEquals(45, DefenseConfig.YEAR_DAYS)
        val expected = mapOf(
            5 to "元宵", 10 to "清明", 15 to "端午", 19 to "七夕",
            23 to "中元·鬼门开", 28 to "中秋", 33 to "重阳", 39 to "冬至", 45 to "除夕"
        )
        for ((day, name) in expected) {
            assertEquals(name, DefenseConfig.festivalOn(day)?.name)
        }
        assertNull(DefenseConfig.festivalOn(1))
        assertNull(DefenseConfig.festivalOn(22))
        // 预兆日为节日的前一天
        assertEquals("中元·鬼门开", DefenseConfig.omenFestivalOn(22)?.name)
        assertEquals("元宵", DefenseConfig.omenFestivalOn(4)?.name)
        assertNull(DefenseConfig.omenFestivalOn(23))
        // 下一节日
        assertEquals("元宵", DefenseConfig.nextFestival(1)?.first?.name)
        assertEquals(4, DefenseConfig.nextFestival(1)?.second)
        assertEquals(0, DefenseConfig.nextFestival(23)?.second)
        assertNull(DefenseConfig.nextFestival(46))
    }

    @Test
    fun calendar_advance_day_and_year_rollover() {
        val s = baseState()
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
        val r = DefenseFlow.advanceDay(s)
        assertNotNull(r)
        assertEquals(2, s.calendarDay)
        // 推进到预兆日（第 4 天）锁定元宵预算
        DefenseFlow.advanceDay(s)
        val omen = DefenseFlow.advanceDay(s)
        assertEquals(4, s.calendarDay)
        assertEquals("yuanxiao", omen?.omenFestival?.id)
        assertEquals("yuanxiao", s.lockedWaveFestival)
        assertTrue(s.lockedWaveBudget > 0f)
        // 推进到元宵当天：待迎战，不能继续推进
        val fest = DefenseFlow.advanceDay(s)
        assertEquals(5, s.calendarDay)
        assertEquals("yuanxiao", fest?.pendingFestival?.id)
        assertNull(DefenseFlow.advanceDay(s))
        assertEquals(5, s.calendarDay)
        // 年末翻年
        s.calendarDay = 45
        s.lastDefendedKey = DefenseFlow.defendedKey(1, 45)
        DefenseFlow.advanceDay(s)
        assertEquals(2, s.calendarYear)
        assertEquals(1, s.calendarDay)
    }

    // ---------------- 压力系数与预算钳制 ----------------

    @Test
    fun pressure_coefficients() {
        val byId = DefenseConfig.FESTIVALS.associateBy { it.id }
        assertEquals(0.35f, byId["yuanxiao"]!!.pressure, 0.001f)
        assertEquals(0.50f, byId["qingming"]!!.pressure, 0.001f)
        assertEquals(0.60f, byId["duanwu"]!!.pressure, 0.001f)
        assertEquals(0.55f, byId["qixi"]!!.pressure, 0.001f)
        assertEquals(1.10f, byId["zhongyuan"]!!.pressure, 0.001f)
        assertEquals(0.75f, byId["zhongqiu"]!!.pressure, 0.001f)
        assertEquals(0.80f, byId["chongyang"]!!.pressure, 0.001f)
        assertEquals(0.90f, byId["dongzhi"]!!.pressure, 0.001f)
        assertEquals(1.00f, byId["chuxi"]!!.pressure, 0.001f)
        // 中元全年最大、带鬼王 Boss；除夕年兽 Boss；冬至寒潮
        assertEquals(DefenseConfig.FESTIVALS.maxOf { it.pressure }, byId["zhongyuan"]!!.pressure, 0.001f)
        assertEquals(DefenseConfig.EnemyKind.BOSS_GHOST_KING, byId["zhongyuan"]!!.bossKind)
        assertEquals(DefenseConfig.EnemyKind.BOSS_NIAN, byId["chuxi"]!!.bossKind)
        assertTrue(byId["dongzhi"]!!.winter)
        // 年份系数递增
        assertEquals(1f, DefenseConfig.yearCoefficient(1), 0.001f)
        assertEquals(1.25f, DefenseConfig.yearCoefficient(2), 0.001f)
        assertEquals(1.5f, DefenseConfig.yearCoefficient(3), 0.001f)
    }

    @Test
    fun budget_clamp_bounds() {
        // 躺平：无塔无守卫，实际战力低于基准 75%，按 75% 算
        val weak = baseState()
        weak.beasts.forEach { it.count = 0 }
        val baseline = DefenseConfig.hallBaselinePower(1)
        assertTrue(DefenseConfig.playerDefensePower(weak) < baseline * 0.75f)
        assertEquals(baseline * 0.75f, DefenseConfig.effectiveBasePower(weak), 0.01f)
        // 超额准备：堆满高等级塔与守卫，按 130% 封顶
        val strong = baseState()
        var uid = 100
        for (i in 0 until 6) {
            strong.buildings.add(
                BuildingState(uid++, BuildingType.XUANWU_CANNON, 8, gridX = i * 4, gridY = 0, footprintW = 3, footprintH = 3)
            )
        }
        strong.beast(BeastType.XUANWU).count = 10
        assertTrue(DefenseConfig.playerDefensePower(strong) > baseline * 1.3f)
        assertEquals(baseline * 1.3f, DefenseConfig.effectiveBasePower(strong), 0.01f)
        // 预算 = 有效基准 × 压力系数 × 年份系数
        val festival = DefenseConfig.festivalById("zhongyuan")!!
        assertEquals(
            DefenseConfig.effectiveBasePower(weak) * 1.10f,
            DefenseConfig.waveBudget(weak, festival), 0.01f
        )
        weak.calendarYear = 2
        assertEquals(
            DefenseConfig.effectiveBasePower(weak) * 1.10f * 1.25f,
            DefenseConfig.waveBudget(weak, festival), 0.01f
        )
    }

    @Test
    fun wave_generation_matches_budget_and_boss() {
        val festival = DefenseConfig.festivalById("zhongyuan")!!
        val specs = DefenseConfig.generateWave(festival, 1000f, hallLevel = 3, year = 1, seed = 42L)
        val total = specs.sumOf { it.power.toDouble() }.toFloat()
        assertTrue("总战力 $total 应接近预算 1000", total in 850f..1200f)
        assertTrue(specs.any { it.boss && it.kind == DefenseConfig.EnemyKind.BOSS_GHOST_KING })
        // 确定性：同 seed 同构成
        val again = DefenseConfig.generateWave(festival, 1000f, hallLevel = 3, year = 1, seed = 42L)
        assertEquals(specs.size, again.size)
        assertEquals(specs.map { it.kind }, again.map { it.kind })
        // 小预算也有敌人
        val small = DefenseConfig.generateWave(
            DefenseConfig.festivalById("yuanxiao")!!, 55f, hallLevel = 1, year = 1, seed = 7L
        )
        assertTrue(small.isNotEmpty())
    }

    // ---------------- 统御值 ----------------

    @Test
    fun command_cap_scales_with_hall() {
        assertEquals(8, DefenseConfig.commandCap(1))
        assertEquals(12, DefenseConfig.commandCap(2))
        assertEquals(44, DefenseConfig.commandCap(10))
        assertTrue(DefenseConfig.commandCap(5) > DefenseConfig.commandCap(4))
    }

    @Test
    fun deploy_guard_respects_pool_and_command() {
        val s = baseState()
        // 新档池中 2 只九尾狐（统御 2/只，大殿 1 级上限 8）
        assertEquals(2, s.beast(BeastType.NINE_TAIL_FOX).count)
        val engine = DefenseEngine(s, DefenseConfig.festivalById("yuanxiao")!!, budget = 55f)
        assertTrue(engine.canDeploy(BeastType.NINE_TAIL_FOX))
        assertTrue(engine.deployGuard(BeastType.NINE_TAIL_FOX, 10, 10))
        assertEquals(1, s.beast(BeastType.NINE_TAIL_FOX).count)
        assertEquals(2, engine.commandUsed())
        // 建筑占位上不能部署（大殿在 18,20 占 4×4）
        assertFalse(engine.deployGuard(BeastType.NINE_TAIL_FOX, 19, 21))
        // 池中没训练的异兽不能派
        assertFalse(engine.canDeploy(BeastType.QIONGQI))
        assertFalse(engine.deployGuard(BeastType.QIONGQI, 10, 12))
        // 统御上限：塞满池子也派不出超过上限的守卫
        s.beast(BeastType.NINE_TAIL_FOX).count = 20
        var deployed = 1
        while (engine.deployGuard(BeastType.NINE_TAIL_FOX, 5 + deployed, 5)) deployed++
        assertTrue(engine.commandUsed() <= engine.commandCap)
        assertEquals(4, deployed) // 8 统御 / 每只 2 = 4 只
    }

    // ---------------- 重开 20% 折算 ----------------

    @Test
    fun restart_retention_math() {
        assertEquals(Resources(200, 100, 60), DefenseConfig.retainedResources(Resources(1000, 500, 300)))
        assertEquals(2, DefenseConfig.retainedBuildingCount(10))
        assertEquals(1, DefenseConfig.retainedBuildingCount(3))
        assertEquals(1, DefenseConfig.retainedBuildingCount(5))
        assertEquals(0, DefenseConfig.retainedBuildingCount(0))
        assertEquals(2, DefenseConfig.retainedBeastLevel(10))
        assertEquals(1, DefenseConfig.retainedBeastLevel(4))
        assertEquals(1, DefenseConfig.retainedBeastLevel(1))
    }

    @Test
    fun restart_state_keeps_twenty_percent() {
        val old = baseState()
        old.resources = Resources(1000, 500, 300)
        old.calendarYear = 2
        old.calendarDay = 23
        // 补到 11 座建筑（除大殿外 10 座）
        var uid = 100
        repeat(6) {
            old.buildings.add(
                BuildingState(uid++, BuildingType.QINGLUAN_TOWER, 3, gridX = it * 4, gridY = 0, footprintW = 2, footprintH = 2)
            )
        }
        old.beast(BeastType.QIONGQI).level = 10
        old.beast(BeastType.QIONGQI).count = 5
        old.buildings.first { it.type == BuildingType.BEAST_NEST }.level = 2

        val s = DefenseFlow.buildRestartState(old, seed = 99L)
        assertEquals(Resources(200, 100, 60), s.resources)
        assertEquals(2, s.pendingBuildings.size) // 10 座非大殿建筑保留 20%
        assertTrue(s.pendingBuildings.none { it.type == BuildingType.TOWN_HALL })
        assertEquals(1, GameConfig.townHallLevel(s))
        assertEquals(2, s.beast(BeastType.QIONGQI).level) // 10 级折算 20%
        assertEquals(0, s.beast(BeastType.QIONGQI).count)
        assertTrue(BeastType.QIONGQI in s.retainedUnlocks) // 解锁保留
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
    }

    // ---------------- 大殿摧毁判定与引擎模拟 ----------------

    @Test
    fun hall_destroyed判定() {
        assertTrue(DefenseConfig.isHallDestroyed(listOf(BuildingType.TOWN_HALL)))
        assertFalse(DefenseConfig.isHallDestroyed(listOf(BuildingType.JADE_MINE)))
        assertFalse(DefenseConfig.isHallDestroyed(emptyList()))
    }

    @Test
    fun defense_simulation_victory_and_survivors_return() {
        val s = baseState()
        // 强力防御：高等级玄龟炮 + 青鸾塔 + 守卫
        var uid = 100
        s.buildings.add(BuildingState(uid++, BuildingType.XUANWU_CANNON, 8, gridX = 14, gridY = 14, footprintW = 3, footprintH = 3))
        s.buildings.add(BuildingState(uid++, BuildingType.QINGLUAN_TOWER, 8, gridX = 24, gridY = 14, footprintW = 2, footprintH = 2))
        s.beast(BeastType.NINE_TAIL_FOX).count = 4
        val engine = DefenseEngine(s, DefenseConfig.festivalById("yuanxiao")!!, budget = 55f)
        assertTrue(engine.deployGuard(BeastType.NINE_TAIL_FOX, 16, 18))
        assertTrue(engine.deployGuard(BeastType.NINE_TAIL_FOX, 22, 18))
        assertEquals(2, s.beast(BeastType.NINE_TAIL_FOX).count)
        engine.start()
        var t = 0f
        while (engine.result == null && t < 320f) {
            engine.tick(0.1f)
            t += 0.1f
        }
        val r = engine.result
        assertNotNull(r)
        assertTrue("应守住元宵小兽潮", r!!.won)
        assertTrue(r.enemiesKilled > 0)
        // 结算：存活守卫返还池子，被摧毁建筑永久移除，奖励入账
        val buildingsBefore = s.buildings.size
        val jadeBefore = s.resources.jade
        DefenseFlow.applyVictory(s, r)
        assertEquals(buildingsBefore - r.destroyedUids.size, s.buildings.size)
        assertEquals(2 + (r.survivors[BeastType.NINE_TAIL_FOX] ?: 0), s.beast(BeastType.NINE_TAIL_FOX).count)
        assertTrue(s.resources.jade >= jadeBefore)
        assertEquals(1, s.defenseWinsTotal)
    }

    @Test
    fun defense_simulation_hall_falls_without_defense() {
        val s = baseState()
        s.beasts.forEach { it.count = 0 } // 没训练异兽，只能干瞪眼
        // 中元级预算打无塔无守卫的基地，大殿必倒
        val engine = DefenseEngine(s, DefenseConfig.festivalById("zhongyuan")!!, budget = 3000f)
        engine.start()
        var t = 0f
        while (engine.result == null && t < 320f) {
            engine.tick(0.1f)
            t += 0.1f
        }
        val r = engine.result
        assertNotNull(r)
        assertFalse(r!!.won)
        assertTrue(DefenseConfig.isHallDestroyed(r.destroyedTypes))
    }
}
