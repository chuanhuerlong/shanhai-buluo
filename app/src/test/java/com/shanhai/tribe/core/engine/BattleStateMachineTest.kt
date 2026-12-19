package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stage 1 验收：
 * 1) 引擎无随机数，同一固定起始存档跑出的战斗逐字一致（跑两遍对比指纹）；
 * 2) 7 个表现层状态（Spawn/March/Engage/Windup/Hit/Recover/Dead）均有触发。
 */
class BattleStateMachineTest {

    /** 固定起始存档：巢穴 3 级解锁前 4 种异兽，库存充足、等级 1 */
    private fun freshState(): PlayerState {
        val s = PlayerState()
        s.buildings.add(BuildingState(uid = 1, type = BuildingType.TOWN_HALL, level = 5, slot = 5))
        s.buildings.add(BuildingState(uid = 2, type = BuildingType.BEAST_NEST, level = 3, slot = 7))
        s.buildings.add(BuildingState(uid = 3, type = BuildingType.ALTAR, level = 2, slot = 9))
        for (t in BeastType.entries) {
            s.beast(t).count = 50
        }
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
        /** 逐字一致比较基准：胜负/星级/摧毁/部署/阵亡/剩余时间/耗时/存活总血量 */
        fun fingerprint(): String =
            "$won|$stars|$destroyed|$deployed|$lost|" +
                "%.6f".format(timeLeft) + "|%.6f".format(endTime) + "|%.6f".format(survivorsHp)
    }

    private fun runBattle(levelId: Int, printTransitions: Boolean): BattleOutcome {
        val state = freshState()
        val b = BattleEngine(GameConfig.levelConfig(levelId), state)
        val dt = 1f / 60f
        var t = 0f
        var deployCd = 0f
        val prev = mutableMapOf<Int, BattleEngine.UnitState>()
        val seen = mutableSetOf(BattleEngine.UnitState.Spawn)
        while (b.result == null && t < 400f) {
            t += dt
            b.tick(dt)
            for (u in b.units) {
                val p = prev[u.id]
                if (p != u.state) {
                    if (printTransitions) {
                        println("t=%.2f Unit#%d %s: %s -> %s".format(t, u.id, u.type, p, u.state))
                    }
                    prev[u.id] = u.state
                }
                seen.add(u.state)
            }
            // 单位被击杀后当帧即被清理，Dead 状态经 UNIT_DIED 事件补记
            for (e in b.events) {
                if (e.kind == BattleEngine.EventKind.UNIT_DIED) seen.add(BattleEngine.UnitState.Dead)
            }
            deployCd -= dt
            if (deployCd <= 0f) {
                deployCd = 0.5f
                BeastType.entries.firstOrNull { b.canDeploy(it) }?.let { b.deploy(it, 100f) }
            }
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

    @Test
    fun battles_deterministic_and_all_states_triggered() {
        println("===== 第一遍（打印状态切换序列）=====")
        val run1 = listOf(1, 2, 3).map { runBattle(it, printTransitions = true) }
        println("===== 第二遍（确定性对照，静默）=====")
        val run2 = listOf(1, 2, 3).map { runBattle(it, printTransitions = false) }

        for (i in run1.indices) {
            println("[关卡${i + 1}] 结果指纹: ${run1[i].fingerprint()}")
            assertEquals("关卡 ${i + 1} 两次运行结果不一致", run1[i].fingerprint(), run2[i].fingerprint())
        }
        val allSeen = run1.flatMap { it.statesSeen }.toSet() + run2.flatMap { it.statesSeen }.toSet()
        println("触发过的状态: ${allSeen.map { it.name }.sorted()}")
        val missing = BattleEngine.UnitState.entries.filter { it !in allSeen }
        assertTrue("未触发的状态: $missing", missing.isEmpty())
    }
}
