package com.shanhai.tribe

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.security.MessageDigest

/**
 * Stage 1 三关战斗指纹（无头 JVM 重放）。
 *
 * 指纹定义：数值层事件流（kind|x|value|unitId 拼接后 MD5） + 结算字段。
 * 事件中的 y 坐标属于表现层出生分道（先锋 +16 / 后阵 -16），不参与任何数值、
 * 目标选择、弹道或溅射计算，故不计入指纹 —— 阵型改造前后指纹逐字一致。
 */
class FingerprintTest {

    companion object {
        const val DT = 1f / 60f

        /** 部署脚本 x：与阵型顺序一一对应 */
        val DEPLOY_X = listOf(180f, 240f, 300f, 360f, 120f)

        /** 首次运行产出后固定，防止后续改动静默改变战斗数值 */
        val EXPECTED: Map<Int, String> = mapOf(
            1 to "won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=149.82 md5=fa9b734e94673e756632d7920c312882",
            2 to "won=true stars=3 destroyed=3 deployed=5 lost=1 timeLeft=137.81 md5=15f35f466d25ced5361efe01704b38a1",
            3 to "won=true stars=2 destroyed=4 deployed=5 lost=2 timeLeft=123.50 md5=804d5eb16d9f0e07d9f47766076cf2fc"
        )
    }

    private fun newState(): PlayerState {
        val s = PlayerState(
            buildings = mutableListOf(
                BuildingState(uid = 1, type = BuildingType.BEAST_NEST, level = 6)
            )
        )
        for (type in GameConfig.defaultFormation()) {
            if (type != null) s.beast(type).count = 10
        }
        s.formation = GameConfig.defaultFormation()
        return s
    }

    data class Fingerprint(
        val won: Boolean,
        val stars: Int,
        val destroyed: Int,
        val deployed: Int,
        val lost: Int,
        val timeLeft: Float,
        val md5: String
    ) {
        override fun toString(): String =
            "won=$won stars=$stars destroyed=$destroyed deployed=$deployed lost=$lost " +
                "timeLeft=${"%.2f".format(timeLeft)} md5=$md5"
    }

    private fun runLevel(id: Int): Fingerprint {
        val state = newState()
        val battle = BattleEngine(GameConfig.levelConfig(id), state)
        val formation = state.formation.filterNotNull()
        val queue = formation.toMutableList()
        var nextX = 0
        var step = 0
        while (battle.result == null && step < 360 * 120) {
            if (queue.isNotEmpty() && battle.deploy(queue.first(), DEPLOY_X[nextX])) {
                queue.removeAt(0)
                nextX++
            }
            battle.tick(DT)
            step++
        }
        val r = battle.result
        assertNotNull("level $id must finish", r)
        r!!
        val sb = StringBuilder()
        for (e in battle.events) {
            sb.append(e.kind.name).append('|')
                .append(e.x.toInt()).append('|')
                .append(e.value.toInt()).append('|')
                .append(e.unitId).append(';')
        }
        val md5 = MessageDigest.getInstance("MD5")
            .digest(sb.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return Fingerprint(r.won, r.stars, r.destroyed, r.deployed, r.lost, r.timeLeft, md5)
    }

    @Test
    fun stage1Fingerprints() {
        for (id in 1..3) {
            val fp = runLevel(id)
            println("Level $id: $fp")
            val exp = EXPECTED[id]
            if (exp != null) assertEquals("Level $id fingerprint changed", exp, fp.toString())
        }
    }
}
