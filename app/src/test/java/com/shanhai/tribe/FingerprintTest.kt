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

class FingerprintTest {

    companion object {
        const val DT = 1f / 60f
        val DEPLOY_CELLS = listOf(0 to 0, 17 to 0, 0 to 17, 17 to 17, 8 to 16)
        val EXPECTED: Map<Int, String> = mapOf(
            1 to "won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=161.75 md5=c400003bf190aa70e2e549341b50af59",
            2 to "won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=157.56 md5=50896d2f0aecffe5db646fc2b74c8274",
            3 to "won=true stars=3 destroyed=4 deployed=5 lost=0 timeLeft=149.62 md5=0fa042c650fe4779251fc00ae5810f63"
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
        battle.dew = 500f
        val queue = state.formation.filterNotNull().toMutableList()
        var nextCell = 0
        for (type in queue) {
            if (nextCell < DEPLOY_CELLS.size) {
                val (gx, gy) = DEPLOY_CELLS[nextCell]
                if (battle.deploy(type, gx, gy)) nextCell++
            }
        }
        battle.startCombat()
        var step = 0
        while (battle.result == null && step < 360 * 120) {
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
                .append(e.unitId).append('|')
                .append(e.buildingId).append(';')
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
