package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.security.MessageDigest

/**
 * E18 审计回应：JVM 字节级重放 harness（无 Android 依赖）。
 *
 * 生产 UI 以真实帧间隔驱动 [BattleEngine.tick]，可变 dt 使帧间浮点累加无法保证逐位一致，
 * 此前仅有决策级可复现。本测试将 dt 固定为 1/60，逐步重放三关：
 *
 *  1) 每步 dump 本步新增事件流与关键数值状态（单位位置/HP/护盾/冷却、建筑 HP/冷却、
 *     弹道位置、胜负、灵露、剩余时间），浮点一律以 IEEE754 raw bits 输出；
 *  2) 全量 dump 逐字比对：同一关卡连跑三遍 dump 必须逐字相等（内存比对，非仅 MD5）；
 *  3) 以 Stage 1 相同驱动脚本（相同初始存档、阵型部署顺序、部署 x、固定 dt）重放，
 *     结算行与数值事件流 MD5 必须与 Stage 1 基线逐字一致。
 *
 * 结论：固定 dt 下引擎为字节级确定性，可变 dt 仅为生产渲染路径的已知偏差。
 */
class ReplayFingerprintTest {

    companion object {
        const val DT = 1f / 60f

        /** 部署脚本 x：与 Stage 1 FingerprintTest 一致，保证基线可复现 */
        val DEPLOY_X = listOf(180f, 240f, 300f, 360f, 120f)

        /** Stage 1 基线（FingerprintTest 首轮产出，防止后续改动静默改变战斗数值） */
        val STAGE1: Map<Int, String> = mapOf(
            1 to "won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=149.82 md5=fa9b734e94673e756632d7920c312882",
            2 to "won=true stars=3 destroyed=3 deployed=5 lost=1 timeLeft=137.81 md5=15f35f466d25ced5361efe01704b38a1",
            3 to "won=true stars=2 destroyed=4 deployed=5 lost=2 timeLeft=123.50 md5=804d5eb16d9f0e07d9f47766076cf2fc"
        )

        /** 字节级 dump 的 MD5 基线（首轮运行产出后固定） */
        val DUMP_MD5: Map<Int, String> = mapOf(
            1 to "7819945dcf94d80198a9da7c8271810c",
            2 to "b891f45bb891c20a8bd77900a71c5556",
            3 to "3b858f756dfb3d80986cf06ef6055b7b"
        )
    }

    /** 与 FingerprintTest 相同的固定起始存档：巢穴 6 级 + 默认阵型库存充足 */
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

    data class Run(
        val dump: String,
        val md5: String,
        val steps: Int,
        val stage1Line: String
    )

    private fun md5(s: String): String = MessageDigest.getInstance("MD5")
        .digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun runLevel(id: Int): Run {
        val state = newState()
        val battle = BattleEngine(GameConfig.levelConfig(id), state)
        val queue = state.formation.filterNotNull().toMutableList()
        var nextX = 0
        var step = 0
        val dump = StringBuilder()
        while (battle.result == null && step < 360 * 120) {
            val evBase = battle.events.size
            if (queue.isNotEmpty() && battle.deploy(queue.first(), DEPLOY_X[nextX])) {
                queue.removeAt(0)
                nextX++
            }
            battle.tick(DT)
            step++
            dump.append('S').append(step)
            if (evBase < battle.events.size) {
                dump.append("E")
                for (i in evBase until battle.events.size) {
                    val e = battle.events[i]
                    dump.append(e.kind.name).append(':')
                        .append(e.x.toRawBits()).append(':')
                        .append(e.value.toRawBits()).append(':')
                        .append(e.unitId).append(';')
                }
            }
            for (u in battle.units) {
                dump.append('U').append(u.id).append(':').append(u.state.name)
                    .append(':').append(u.x.toRawBits())
                    .append(':').append(u.y.toRawBits())
                    .append(':').append(u.hp.toRawBits())
                    .append(':').append(u.shield.toRawBits())
                    .append(':').append(u.cooldown.toRawBits())
                    .append(';')
            }
            for (b in battle.buildings) {
                dump.append('B').append(b.id).append(':')
                    .append(b.hp.toRawBits()).append(':')
                    .append(b.cooldown.toRawBits()).append(';')
            }
            for (p in battle.projectiles) {
                dump.append('P').append(p.id).append(':')
                    .append(p.x.toRawBits()).append(':')
                    .append(p.targetId).append(';')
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
        // Stage 1 兼容结算行：数值事件流 MD5 + 结算字段
        val sb = StringBuilder()
        for (e in battle.events) {
            sb.append(e.kind.name).append('|')
                .append(e.x.toInt()).append('|')
                .append(e.value.toInt()).append('|')
                .append(e.unitId).append(';')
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
            assertEquals("level $id Stage1 基线", STAGE1[id], runs[0].stage1Line)
        }
        for ((id, runs) in all) {
            val lines = runs[0].dump.lineSequence().toList()
            println("Level $id: steps=${runs[0].steps} dumpMd5=${runs[0].md5}")
            println("  Stage1: ${runs[0].stage1Line}")
            println("  step1:  ${lines.first()}")
            println("  stepN:  ${lines.last { it.isNotEmpty() }}")
        }
        for ((id, runs) in all) {
            assertEquals("level $id 字节级 dump 基线", DUMP_MD5[id], runs[0].md5)
        }
    }
}
