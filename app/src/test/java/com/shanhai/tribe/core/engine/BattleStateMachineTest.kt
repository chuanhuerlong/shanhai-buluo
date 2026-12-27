package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleStateMachineTest {

    private fun freshState(): PlayerState {
        val s = PlayerState()
        s.buildings.add(BuildingState(uid = 1, type = BuildingType.TOWN_HALL, level = 5))
        s.buildings.add(BuildingState(uid = 2, type = BuildingType.BEAST_NEST, level = 6))
        s.buildings.add(BuildingState(uid = 3, type = BuildingType.ALTAR, level = 2))
        for (t in BeastType.entries) s.beast(t).count = 50
        return s
    }

    private data class BattleOutcome(
        val won: Boolean,
        val stars: Int,
        val destroyed: Int,
        val deployed: Int,
        val lost: Int,
        val timeLeft: Float,
        val endTime: Float,
        val survivorsHp: Float,
        val statesSeen: Set<BattleEngine.UnitState>
    ) {
        fun fingerprint(): String =
            "$won|$stars|$destroyed|$deployed|$lost|" +
                "%.6f".format(timeLeft) + "|%.6f".format(endTime) + "|%.6f".format(survivorsHp)
    }

    private fun runBattle(levelId: Int): BattleOutcome {
        val state = freshState()
        val b = BattleEngine(GameConfig.levelConfig(levelId), state)
        b.dew = 500f
        val dt = 1f / 60f
        var t = 0f
        val prev = mutableMapOf<Int, BattleEngine.UnitState>()
        val seen = mutableSetOf(BattleEngine.UnitState.Spawn)
        val cells = listOf(0 to 0, 17 to 0, 0 to 17, 17 to 17, 8 to 16, 16 to 8, 1 to 8, 8 to 1)
        for (type in listOf(BeastType.NINE_TAIL_FOX, BeastType.QIONGQI, BeastType.TAOTIE, BeastType.XUANWU, BeastType.ZHULONG)) {
            val cell = cells.firstOrNull { (gx, gy) -> b.canDeployAt(gx, gy) }
            if (cell != null) b.deploy(type, cell.first, cell.second)
        }
        assertTrue("至少部署一只异兽", b.deployedCount > 0)
        b.startCombat()
        while (b.result == null && t < 400f) {
            t += dt
            b.tick(dt)
            for (u in b.units) {
                val p = prev[u.id]
                if (p != u.state) prev[u.id] = u.state
                seen.add(u.state)
            }
            for (e in b.events) {
                if (e.kind == BattleEngine.EventKind.UNIT_DIED) seen.add(BattleEngine.UnitState.Dead)
            }
            b.events.clear()
        }
        val r = b.result
        return BattleOutcome(
            won = r?.won ?: false,
            stars = r?.stars ?: 0,
            destroyed = r?.destroyed ?: 0,
            deployed = r?.deployed ?: 0,
            lost = r?.lost ?: 0,
            timeLeft = r?.timeLeft ?: -1f,
            endTime = t,
            survivorsHp = b.units.sumOf { it.hp.toDouble() }.toFloat(),
            statesSeen = seen
        )
    }

    private fun deathStateSeen(): Boolean {
        val cfg = GameConfig.LevelConfig(
            id = 100, name = "阵亡测试", chapter = 1, enemyHpMul = 1f,
            timeLimitSec = 180,
            spawns = listOf(
                GameConfig.EnemySpawn(BuildingType.XUANWU_CANNON, 8, 8, 8),
                GameConfig.EnemySpawn(BuildingType.TOWN_HALL, 1, 8, 14)
            )
        )
        val b = BattleEngine(cfg, freshState())
        assertTrue(b.deploy(BeastType.NINE_TAIL_FOX, 5, 8))
        b.startCombat()
        var dead = false
        repeat(600) {
            b.tick(1f / 60f)
            if (b.events.any { e -> e.kind == BattleEngine.EventKind.UNIT_DIED }) dead = true
            b.events.clear()
        }
        return dead
    }

    @Test
    fun battles_deterministic_and_all_states_triggered() {
        val run1 = (1..3).map { runBattle(it) }
        val run2 = (1..3).map { runBattle(it) }
        for (i in run1.indices) {
            println("[关卡${i + 1}] 结果指纹: ${run1[i].fingerprint()}")
            assertEquals("关卡 ${i + 1} 两次运行结果不一致", run1[i].fingerprint(), run2[i].fingerprint())
        }
        val allSeen = run1.flatMap { it.statesSeen }.toSet() + run2.flatMap { it.statesSeen }.toSet() +
            if (deathStateSeen()) setOf(BattleEngine.UnitState.Dead) else emptySet()
        println("触发过的状态: ${allSeen.map { it.name }.sorted()}")
        val missing = BattleEngine.UnitState.entries.filter { it !in allSeen }
        assertTrue("未触发的状态: $missing", missing.isEmpty())
    }
}
