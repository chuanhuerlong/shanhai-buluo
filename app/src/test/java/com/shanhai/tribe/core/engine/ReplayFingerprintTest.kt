package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.security.MessageDigest

class ReplayFingerprintTest {

    companion object {
        const val DT = 1f / 60f
        val DEPLOY_CELLS = listOf(0 to 0, 17 to 0, 0 to 17, 17 to 17, 8 to 16)
        val STAGE1: Map<Int, String> = mapOf(
            1 to "won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=161.75 md5=c400003bf190aa70e2e549341b50af59",
            2 to "won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=157.56 md5=50896d2f0aecffe5db646fc2b74c8274",
            3 to "won=true stars=3 destroyed=4 deployed=5 lost=0 timeLeft=149.62 md5=0fa042c650fe4779251fc00ae5810f63"
        )
        val DUMP_MD5: Map<Int, String> = mapOf(
            1 to "619c9483b68b2133e8377a93985acfb9",
            2 to "bb31ae06fc716c0659d9c80f9340714a",
            3 to "45e66da028e93443736671a007ae7537"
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

    private data class Run(val dump: String, val md5: String, val steps: Int, val stage1Line: String)

    private fun md5(s: String): String = MessageDigest.getInstance("MD5")
        .digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun runLevel(id: Int): Run {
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
        val dump = StringBuilder()
        var evBase = battle.events.size
        while (battle.result == null && step < 360 * 120) {
            battle.tick(DT)
            step++
            dump.append('S').append(step)
            if (evBase < battle.events.size) {
                dump.append("E")
                for (i in evBase until battle.events.size) {
                    val e = battle.events[i]
                    dump.append(e.kind.name).append(':')
                        .append(e.x.toRawBits()).append(':')
                        .append(e.y.toRawBits()).append(':')
                        .append(e.value.toRawBits()).append(':')
                        .append(e.unitId).append(':')
                        .append(e.buildingId).append(';')
                }
            }
            evBase = battle.events.size
            for (u in battle.units) {
                dump.append('U').append(u.id).append(':').append(u.state.name)
                    .append(':').append(u.gx.toRawBits())
                    .append(':').append(u.gy.toRawBits())
                    .append(':').append(u.hp.toRawBits())
                    .append(':').append(u.shield.toRawBits())
                    .append(':').append(u.cooldown.toRawBits()).append(';')
            }
            for (b in battle.buildings) {
                dump.append('B').append(b.id).append(':')
                    .append(b.hp.toRawBits()).append(':')
                    .append(b.cooldown.toRawBits()).append(';')
            }
            for (p in battle.projectiles) {
                dump.append('P').append(p.id).append(':').append(p.x.toRawBits())
                    .append(':').append(p.y.toRawBits()).append(':').append(p.targetId).append(';')
            }
            val r = battle.result
            dump.append('R').append(if (r == null) "-" else if (r.won) "win" else "lose")
            dump.append("D").append(battle.dew.toRawBits())
            dump.append("T").append(battle.timeLeft.toRawBits())
            dump.append('\n')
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
        val line = "won=${r.won} stars=${r.stars} destroyed=${r.destroyed} deployed=${r.deployed} " +
            "lost=${r.lost} timeLeft=${"%.2f".format(r.timeLeft)} md5=${md5(sb.toString())}"
        return Run(dump.toString(), md5(dump.toString()), step, line)
    }

    @Test
    fun replayByteFingerprint() {
        val all = (1..3).map { id -> id to (1..3).map { runLevel(id) } }
        for ((id, runs) in all) {
            assertEquals("level $id dumpMd5 run1 vs run2", runs[0].md5, runs[1].md5)
            assertEquals("level $id dumpMd5 run1 vs run3", runs[0].md5, runs[2].md5)
            assertEquals("level $id 逐字 dump run1 vs run2", runs[0].dump, runs[1].dump)
            assertEquals("level $id 逐字 dump run1 vs run3", runs[0].dump, runs[2].dump)
            val exp = STAGE1[id]
            if (exp != null) assertEquals("level $id Stage1 基线", exp, runs[0].stage1Line)
        }
        for ((id, runs) in all) {
            val lines = runs[0].dump.lineSequence().toList()
            println("Level $id: steps=${runs[0].steps} dumpMd5=${runs[0].md5}")
            println("  Stage1: ${runs[0].stage1Line}")
            println("  step1:  ${lines.first()}")
            println("  stepN:  ${lines.last { it.isNotEmpty() }}")
            val exp = DUMP_MD5[id]
            if (exp != null) assertEquals("level $id 字节级 dump 基线", exp, runs[0].md5)
        }
    }
}
