package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.ObstacleState
import com.shanhai.tribe.core.model.ObstacleType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** fix7：障碍物实体 / 批量训练 */
class ObstacleBatchTest {

    @Test
    fun obstacles_never_spawn_on_buildings() {
        val s = SaveManager.newGame()
        assertTrue(s.obstacles.isNotEmpty()) // 初始预置
        repeat(50) { ObstacleEngine.spawnOne(s, Random(it.toLong())) }
        for (o in s.obstacles) {
            for (b in s.buildings.filter { it.placed() }) {
                assertFalse(GameConfig.rectsOverlap(
                    o.gridX, o.gridY, o.type.footprint, o.type.footprint,
                    b.gridX, b.gridY, GameConfig.footprintOf(b).first, GameConfig.footprintOf(b).second))
            }
        }
        assertTrue(s.obstacles.size <= ObstacleEngine.MAX_OBSTACLES)
    }

    @Test
    fun obstacle_blocks_placement_and_clear_costs_wood() {
        val s = SaveManager.newGame()
        s.obstacles.clear()
        s.obstacles.add(ObstacleState(999, ObstacleType.TREE, 10, 10))
        assertFalse(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 10, 10))
        assertFalse(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 11, 11))
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 12, 12))
        s.resources = Resources(0, 40, 0)
        assertFalse(ObstacleEngine.clearObstacle(s, 999)) // 灵木不足（需50）
        assertEquals(1, s.obstacles.size)
        s.resources = Resources(0, 100, 0)
        assertTrue(ObstacleEngine.clearObstacle(s, 999))
        assertEquals(50, s.resources.wood)
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 10, 10))
    }

    @Test
    fun spawn_due_every_two_days_with_catchup_cap() {
        val s = SaveManager.newGame()
        s.obstacles.clear()
        val t0 = 1_000_000_000_000L
        s.obstacleNextSpawnAt = t0
        assertEquals(0, ObstacleEngine.spawnDue(s, t0 - 1, Random(1)))
        // 离线 30 天到期 15 次，单次补生成封顶 3
        assertEquals(ObstacleEngine.MAX_CATCHUP,
            ObstacleEngine.spawnDue(s, t0 + 30L * 24 * 3600 * 1000, Random(2)))
        assertEquals(ObstacleEngine.MAX_CATCHUP, s.obstacles.size)
        // 下次从现在起约 2 天，不连环补
        assertEquals(0, ObstacleEngine.spawnDue(s, t0 + 30L * 24 * 3600 * 1000 + 1000, Random(3)))
    }

    @Test
    fun batch_train_charges_once_and_chains_queue() {
        val s = SaveManager.newGame()
        s.resources = Resources(9999, 9999, 9999)
        val dewBefore = s.resources.dew
        val batch = listOf(BeastType.NINE_TAIL_FOX, BeastType.NINE_TAIL_FOX, BeastType.NINE_TAIL_FOX)
        assertTrue(EconomyEngine.canTrainBatch(s, batch))
        assertTrue(EconomyEngine.startTrainBatch(s, batch, 10_000L))
        assertEquals(3, s.trainingQueue.size)
        val cfg = GameConfig.beastConfig(BeastType.NINE_TAIL_FOX)
        assertEquals(dewBefore - cfg.trainDew * 3, s.resources.dew)
        // 顺序训练：完成时刻逐个顺延
        assertEquals(10_000L + cfg.trainSec * 1000L, s.trainingQueue[0].finishAt)
        assertEquals(10_000L + cfg.trainSec * 3000L, s.trainingQueue[2].finishAt)
    }

    @Test
    fun batch_train_rejected_whole_when_over_capacity() {
        val s = SaveManager.newGame()
        s.resources = Resources(9999, 9999, 9999)
        s.beast(BeastType.NINE_TAIL_FOX).count = 9 // 容量10，只剩1
        val batch = listOf(BeastType.NINE_TAIL_FOX, BeastType.NINE_TAIL_FOX)
        assertFalse(EconomyEngine.canTrainBatch(s, batch))
        val dewBefore = s.resources.dew
        assertFalse(EconomyEngine.startTrainBatch(s, batch, 10_000L))
        assertEquals(0, s.trainingQueue.size)
        assertEquals(dewBefore, s.resources.dew) // 整批拒绝不扣费
    }
}
