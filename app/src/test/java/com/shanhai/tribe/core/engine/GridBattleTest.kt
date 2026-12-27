package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GridBattleTest {

    private fun state(): PlayerState {
        val s = PlayerState()
        // fix8 解锁上调（应龙7/朱雀8/烛龙11/麒麟15）：fixture 巢升至 15 级全解锁
        s.buildings.add(BuildingState(uid = 1, type = BuildingType.BEAST_NEST, level = 15))
        for (t in BeastType.entries) s.beast(t).count = 20
        return s
    }

    private fun level(spawns: List<GameConfig.EnemySpawn>) = GameConfig.LevelConfig(
        id = 99, name = "测试关", chapter = 1, enemyHpMul = 1f,
        timeLimitSec = 180, spawns = spawns
    )

    private fun engine(spawns: List<GameConfig.EnemySpawn>): BattleEngine =
        BattleEngine(level(spawns), state()).also { it.dew = 500f }

    private fun targetType(battle: BattleEngine, type: BeastType): BuildingType {
        val cell = when (type) {
            BeastType.BAIZE -> 2 to 8
            else -> 1 to 8
        }
        assertTrue(battle.deploy(type, cell.first, cell.second))
        battle.startCombat()
        battle.tick(1f / 60f)
        val unit = battle.units.first { it.type == type }
        return battle.buildings.first { it.id == unit.targetId }.type
    }

    @Test
    fun target_preferences_and_fallback() {
        val spawns = listOf(
            GameConfig.EnemySpawn(BuildingType.JADE_MINE, 1, 2, 2),
            GameConfig.EnemySpawn(BuildingType.QINGLUAN_TOWER, 1, 12, 2),
            GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 12)
        )
        assertEquals(BuildingType.QINGLUAN_TOWER, targetType(engine(spawns), BeastType.QIONGQI))
        assertEquals(BuildingType.QINGLUAN_TOWER, targetType(engine(spawns), BeastType.ZHULONG))
        assertEquals(BuildingType.JADE_MINE, targetType(engine(spawns), BeastType.NINE_TAIL_FOX))
        assertEquals(BuildingType.JADE_MINE, targetType(engine(spawns), BeastType.TAOTIE))
        assertEquals(BuildingType.JADE_MINE, targetType(engine(spawns), BeastType.XUANWU))
        assertEquals(BuildingType.JADE_MINE, targetType(engine(spawns), BeastType.YINGLONG))
        assertEquals(BuildingType.JADE_MINE, targetType(engine(spawns), BeastType.ZHUQUE))

        val noTower = engine(listOf(GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 8)))
        assertEquals(BuildingType.TOWN_HALL, targetType(noTower, BeastType.QIONGQI))
    }

    @Test
    fun baize_follows_nearest_allies_target() {
        val battle = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.JADE_MINE, 1, 2, 2),
                GameConfig.EnemySpawn(BuildingType.QINGLUAN_TOWER, 1, 12, 2),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 12)
            )
        )
        assertTrue(battle.deploy(BeastType.NINE_TAIL_FOX, 1, 8))
        assertTrue(battle.deploy(BeastType.BAIZE, 2, 8))
        battle.startCombat()
        battle.tick(1f / 60f)
        val fox = battle.units.first { it.type == BeastType.NINE_TAIL_FOX }
        val baize = battle.units.first { it.type == BeastType.BAIZE }
        assertEquals(fox.targetId, baize.targetId)
    }

    @Test
    fun qingluan_hits_air_and_ground_and_xuangui_only_hits_ground() {
        val qing = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.QINGLUAN_TOWER, 1, 8, 8),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 14)
            )
        )
        // fix8 总案：青鸾对空地（旧口径仅对空已过期）；空地分开两场断言，
        // 同场时塔先打近者，3 秒内另一方未必受伤
        assertTrue(qing.deploy(BeastType.NINE_TAIL_FOX, 5, 8))
        // 先抓引用：青鸾 42 伤/0.5s，九尾 90 血 3 秒内可能阵亡被移除
        val ground = qing.units.first { it.type == BeastType.NINE_TAIL_FOX }
        qing.startCombat()
        repeat(180) { qing.tick(1f / 60f) }
        assertTrue(ground.hp < ground.maxHp)

        val qingAir = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.QINGLUAN_TOWER, 1, 8, 8),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 14)
            )
        )
        assertTrue(qingAir.deploy(BeastType.YINGLONG, 8, 5))
        val air = qingAir.units.first { it.type == BeastType.YINGLONG }
        qingAir.startCombat()
        repeat(180) { qingAir.tick(1f / 60f) }
        assertTrue(air.hp < air.maxHp)

        val xuan = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.XUANWU_CANNON, 1, 8, 8),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 14)
            )
        )
        assertTrue(xuan.deploy(BeastType.TAOTIE, 5, 8))
        assertTrue(xuan.deploy(BeastType.YINGLONG, 8, 5))
        val tank = xuan.units.first { it.type == BeastType.TAOTIE }
        val flyer = xuan.units.first { it.type == BeastType.YINGLONG }
        xuan.startCombat()
        repeat(180) { xuan.tick(1f / 60f) }
        assertTrue(tank.hp < tank.maxHp)
        assertEquals(flyer.maxHp, flyer.hp, 0.001f)
    }

    @Test
    fun deployment_red_zone_and_ground_pathfinding() {
        val battle = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.JADE_MINE, 1, 5, 5),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 12)
            )
        )
        assertTrue(battle.isDeployBlocked(5, 5))
        assertTrue(battle.isDeployBlocked(4, 4))
        assertFalse(battle.isDeployBlocked(3, 3))
        assertTrue(battle.isDeployBlocked(-1, 0))
        assertTrue(battle.deploy(BeastType.XUANWU, 2, 8))
        battle.startCombat()
        var sawPath = false
        repeat(600) {
            battle.tick(1f / 60f)
            val u = battle.units.firstOrNull { it.type == BeastType.XUANWU } ?: return@repeat
            if (u.path.isNotEmpty()) sawPath = true
            for (b in battle.buildings) {
                val inside = u.gx >= b.gx && u.gx < b.gx + b.fw && u.gy >= b.gy && u.gy < b.gy + b.fh
                assertFalse("地面单位进入建筑占位", inside)
            }
        }
        assertTrue(sawPath)
    }

    @Test
    fun flying_unit_moves_directly_over_obstacles() {
        val battle = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.QINGLUAN_TOWER, 1, 5, 5),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 14)
            )
        )
        assertTrue(battle.deploy(BeastType.YINGLONG, 2, 5))
        battle.startCombat()
        repeat(60) { battle.tick(1f / 60f) }
        val u = battle.units.first { it.type == BeastType.YINGLONG }
        assertTrue(u.path.isEmpty())
        assertTrue(u.gx > 2f)
    }

    @Test
    fun loot_comes_only_from_resource_buildings_and_hall_adds_twenty_percent() {
        val player = state()
        val before = player.resources
        val battle = BattleEngine(
            level(
                listOf(
                    GameConfig.EnemySpawn(BuildingType.JADE_MINE, 2, 1, 1),
                    GameConfig.EnemySpawn(BuildingType.WOOD_LODGE, 1, 12, 1),
                    GameConfig.EnemySpawn(BuildingType.DEW_SPRING, 3, 1, 12),
                    GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 7)
                )
            ),
            player
        ).also { it.dew = 500f }
        for (b in battle.buildings) b.hp = if (b.type == BuildingType.TOWN_HALL) 100000f else 1f
        assertTrue(battle.deploy(BeastType.NINE_TAIL_FOX, 0, 5))
        assertTrue(battle.deploy(BeastType.TAOTIE, 13, 5))
        assertTrue(battle.deploy(BeastType.NINE_TAIL_FOX, 5, 13))
        battle.startCombat()
        var steps = 0
        while (battle.lootEntries.size < 3 && steps++ < 600) battle.tick(1f / 60f)
        assertEquals(3, battle.lootEntries.size)
        battle.buildings.first { it.type == BuildingType.TOWN_HALL }.hp = 1f
        steps = 0
        while (battle.result == null && steps++ < 1800) battle.tick(1f / 60f)
        val r = battle.result
        assertNotNull(r)
        r!!
        assertTrue(r.won)
        // fix8 新产出战利品：矿Lv2玉8/h、林Lv1木20/h、泉Lv3露45/h，各×2h
        val base = Resources(16, 40, 90)
        val bonus = base * GameConfig.BATTLE_HALL_LOOT_BONUS
        assertEquals(base + bonus, r.reward)
        assertEquals(bonus, r.hallBonus)
        assertEquals(4, r.lootEntries.size)
        assertEquals(before + base + bonus, player.resources)
    }

    @Test
    fun destroying_only_tower_and_hall_gives_no_resources() {
        val battle = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.QINGLUAN_TOWER, 1, 6, 5),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 8)
            )
        )
        battle.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }.hp = 1f
        battle.buildings.first { it.type == BuildingType.TOWN_HALL }.hp = 100000f
        assertTrue(battle.deploy(BeastType.QIONGQI, 1, 8))
        battle.startCombat()
        var steps = 0
        while (battle.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }.dead.not() && steps++ < 600) {
            battle.tick(1f / 60f)
        }
        assertTrue(battle.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }.dead)
        battle.buildings.first { it.type == BuildingType.TOWN_HALL }.hp = 1f
        steps = 0
        while (battle.result == null && steps++ < 1800) battle.tick(1f / 60f)
        val r = battle.result!!
        assertTrue(r.won)
        assertEquals(Resources.ZERO, r.reward)
        assertTrue(r.lootEntries.isEmpty())
    }

    @Test
    fun reinforcement_deploy_during_battle_and_red_zone_still_rejected() {
        val battle = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.JADE_MINE, 1, 5, 5),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 12)
            )
        )
        assertTrue(battle.deploy(BeastType.XUANWU, 2, 8))
        assertTrue(battle.startCombat())
        repeat(30) { battle.tick(1f / 60f) }
        // 开战后仍可增援部署
        assertTrue(battle.canDeploy(BeastType.NINE_TAIL_FOX))
        assertTrue(battle.deploy(BeastType.NINE_TAIL_FOX, 2, 10))
        assertEquals(2, battle.deployedCount)
        // 红区（建筑占位及周围 1 格）战斗中仍拒绝
        assertFalse(battle.deploy(BeastType.NINE_TAIL_FOX, 5, 5))
        assertFalse(battle.deploy(BeastType.NINE_TAIL_FOX, 4, 4))
        assertEquals(2, battle.deployedCount)
    }

    @Test
    fun hall_destroyed_battle_continues_and_loot_still_counts() {
        val battle = engine(
            listOf(
                GameConfig.EnemySpawn(BuildingType.JADE_MINE, 2, 1, 1),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 7)
            )
        )
        battle.buildings.first { it.type == BuildingType.TOWN_HALL }.hp = 1f
        battle.buildings.first { it.type == BuildingType.JADE_MINE }.hp = 100000f
        // 穷奇优先防御塔、无塔时回落最近目标，先拆大殿
        assertTrue(battle.deploy(BeastType.QIONGQI, 5, 8))
        assertTrue(battle.startCombat())
        var steps = 0
        while (!battle.hallDestroyed && steps++ < 1800) battle.tick(1f / 60f)
        assertTrue(battle.hallDestroyed)
        // 大殿倒后战斗不结束，可继续摧毁资源建筑并计入战利品
        assertEquals(null, battle.result)
        battle.buildings.first { it.type == BuildingType.JADE_MINE }.hp = 1f
        steps = 0
        while (battle.result == null && steps++ < 3600) battle.tick(1f / 60f)
        val r = battle.result!!
        assertTrue(r.won)
        assertTrue(r.lootEntries.any { it.type == BuildingType.JADE_MINE })
        assertTrue(r.reward.jade > 0)
    }

}
