package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.model.ObstacleState
import com.shanhai.tribe.core.model.ObstacleType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import kotlin.random.Random

/**
 * 基地障碍物（fix7）：杂草/树木/石块为实体占格，阻挡建筑放置与移动落点。
 * 随机位置生成（不生成在建筑/已有障碍物上；建筑移开后原位置可再生成），
 * 生成节奏极慢：真实时间约每 2 天一次（按真实时间戳结算，不随游戏时钟暂停），
 * 离线到期下次打开补生成，但单次补生成封顶 [MAX_CATCHUP] 个、同时存在上限
 * [MAX_OBSTACLES] 个，超额到期次数直接丢弃防堆积。点选花少量灵木铲除。
 */
object ObstacleEngine {

    const val SPAWN_INTERVAL_MS = 2L * 24 * 3600 * 1000 // 约 2 天生成一次
    const val MAX_OBSTACLES = 12
    const val MAX_CATCHUP = 3
    const val INITIAL_COUNT = 8

    fun clearCost(type: ObstacleType) = Resources(wood = type.clearWood)

    /** 该矩形是否压到任一障碍物 */
    fun overlapsObstacle(state: PlayerState, gx: Int, gy: Int, fw: Int, fh: Int): Boolean =
        state.obstacles.any {
            GameConfig.rectsOverlap(gx, gy, fw, fh, it.gridX, it.gridY, it.type.footprint, it.type.footprint)
        }

    private fun cellFree(state: PlayerState, type: ObstacleType, gx: Int, gy: Int): Boolean {
        val f = type.footprint
        if (gx < 1 || gy < 1 || gx + f > GameConfig.GRID_N - 1 || gy + f > GameConfig.GRID_N - 1) return false
        val onBuilding = state.buildings.any {
            it.placed() && GameConfig.rectsOverlap(
                gx, gy, f, f, it.gridX, it.gridY,
                GameConfig.footprintOf(it).first, GameConfig.footprintOf(it).second
            )
        }
        return !onBuilding && !overlapsObstacle(state, gx, gy, f, f)
    }

    /** 随机生成一个障碍物（找不到空位返回 null） */
    fun spawnOne(state: PlayerState, random: Random): ObstacleState? {
        if (state.obstacles.size >= MAX_OBSTACLES) return null
        repeat(200) {
            val type = ObstacleType.entries[random.nextInt(ObstacleType.entries.size)]
            val gx = random.nextInt(1, GameConfig.GRID_N - type.footprint)
            val gy = random.nextInt(1, GameConfig.GRID_N - type.footprint)
            if (cellFree(state, type, gx, gy)) {
                val o = ObstacleState(state.nextUid++, type, gx, gy)
                state.obstacles.add(o)
                return o
            }
        }
        return null
    }

    /** 初始预置少量障碍物（新局/旧档迁移），并设定下次生成时间 */
    fun seedInitial(state: PlayerState, now: Long, random: Random = Random(now)) {
        var tries = 0
        while (state.obstacles.size < INITIAL_COUNT && tries < INITIAL_COUNT * 4) {
            spawnOne(state, random) ?: break
            tries++
        }
        if (state.obstacleNextSpawnAt <= 0L) state.obstacleNextSpawnAt = now + SPAWN_INTERVAL_MS
    }

    /**
     * 到期生成结算（启动/回前台/周期调用）：按真实时间戳，
     * 离线到期补生成但单次封顶 [MAX_CATCHUP]，超额丢弃并把下次推到 now+间隔。
     * 返回本次生成个数。
     */
    fun spawnDue(state: PlayerState, now: Long, random: Random = Random(now)): Int {
        if (state.obstacleNextSpawnAt <= 0L) {
            state.obstacleNextSpawnAt = now + SPAWN_INTERVAL_MS
            return 0
        }
        if (now < state.obstacleNextSpawnAt) return 0
        val due = ((now - state.obstacleNextSpawnAt) / SPAWN_INTERVAL_MS + 1).toInt()
        val want = minOf(due, MAX_CATCHUP, MAX_OBSTACLES - state.obstacles.size).coerceAtLeast(0)
        var spawned = 0
        repeat(want) { if (spawnOne(state, random) != null) spawned++ }
        // 无论补了几个，下次都从现在起算约 2 天（防离线堆积连环补）
        state.obstacleNextSpawnAt = now + SPAWN_INTERVAL_MS
        return spawned
    }

    /** 铲除障碍物：扣少量灵木（测试版不扣），资源不足返回 false */
    fun clearObstacle(state: PlayerState, uid: Int): Boolean {
        val o = state.obstacles.firstOrNull { it.uid == uid } ?: return false
        val cost = clearCost(o.type)
        if (!TestMode.canAfford(state, cost)) return false
        TestMode.spend(state, cost)
        state.obstacles.remove(o)
        return true
    }
}
