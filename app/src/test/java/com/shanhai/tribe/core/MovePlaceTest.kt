package com.shanhai.tribe.core

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class MovePlaceTest {

    private fun stateWith(vararg bs: BuildingState): PlayerState {
        val s = PlayerState()
        s.buildings.addAll(bs)
        return s
    }

    private fun b(uid: Int, type: BuildingType, gx: Int, gy: Int): BuildingState {
        val (fw, fh) = GameConfig.footprint(type)
        return BuildingState(uid, type, 1, gridX = gx, gridY = gy, footprintW = fw, footprintH = fh)
    }

    @Test
    fun buildingMaxCount_byHallLevel() {
        // 大殿/异兽巢/升灵台/兽营恒为 1
        assertEquals(1, GameConfig.buildingMaxCount(BuildingType.TOWN_HALL, 10))
        assertEquals(1, GameConfig.buildingMaxCount(BuildingType.BEAST_NEST, 10))
        assertEquals(1, GameConfig.buildingMaxCount(BuildingType.ALTAR, 10))
        // v5.0 采集器上限按大殿表，存储建筑各 2
        assertEquals(1, GameConfig.buildingMaxCount(BuildingType.JADE_MINE, 1))
        assertEquals(2, GameConfig.buildingMaxCount(BuildingType.JADE_MINE, 4))
        assertEquals(5, GameConfig.buildingMaxCount(BuildingType.JADE_MINE, 10))
        assertEquals(2, GameConfig.buildingMaxCount(BuildingType.JADE_STORAGE, 10))
        // v5.0 塔单类上限固定（另受塔总上限约束）；城墙按大殿表
        assertEquals(5, GameConfig.buildingMaxCount(BuildingType.QINGLUAN_TOWER, 1))
        assertEquals(2, GameConfig.buildingMaxCount(BuildingType.LINGYUN_DISK, 15))
        assertEquals(20, GameConfig.buildingMaxCount(BuildingType.WALL, 1))
        assertEquals(300, GameConfig.buildingMaxCount(BuildingType.WALL, 15))
    }

    @Test
    fun canPlaceAt_boundsAndOverlap() {
        val s = stateWith(b(1, BuildingType.TOWN_HALL, 18, 20))
        assertFalse(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, -1, 0))
        assertFalse(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 58, 0)) // 58+3=61 越界
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 57, 0))  // 57+3=60 贴边
        assertFalse(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 16, 19)) // 与大殿重叠
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 5, 5))
    }

    @Test
    fun canPlaceAt_ignoreUid_allowsSelfSpot() {
        val s = stateWith(b(1, BuildingType.JADE_MINE, 7, 29))
        assertFalse(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 7, 29))
        // 移动自检：忽略自身后原位合法（落回原位不判冲突）
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.JADE_MINE, 7, 29, ignoreUid = 1))
    }

    @Test
    fun canBuild_respectsCountLimit() {
        val s = stateWith(
            b(1, BuildingType.TOWN_HALL, 18, 20),
            b(2, BuildingType.QINGLUAN_TOWER, 0, 0),
            b(3, BuildingType.QINGLUAN_TOWER, 0, 3)
        )
        s.resources = Resources(5000, 5000, 0)
        // 大殿 Lv.1：塔上限 2 → 已满，第三座不可建
        assertFalse(EconomyEngine.canBuild(s, BuildingType.QINGLUAN_TOWER, 10, 10))
        assertTrue(EconomyEngine.canBuild(s, BuildingType.JADE_MINE, 10, 10))
        // 大殿升级到 3：塔上限 3 → 可建
        s.buildings.first { it.uid == 1 }.level = 3
        assertTrue(EconomyEngine.canBuild(s, BuildingType.QINGLUAN_TOWER, 10, 10))
    }

    @Test
    fun placeableSpot_returnsValidSpot() {
        val s = stateWith(b(1, BuildingType.TOWN_HALL, 18, 20))
        val (gx, gy) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.QINGLUAN_TOWER, gx, gy))
    }

    @Test
    fun snapToGrid_centerAlign() {
        // 3×3 建筑：世界点落在格 (10,10) 中心 → 左上格 (9,9)
        val (cx, cy) = GameConfig.gridToWorld(10, 10)
        val (gxf, gyf) = GameConfig.worldToGridF(cx, cy)
        val gx = (gxf - 1f).roundToInt()
        val gy = (gyf - 1f).roundToInt()
        assertEquals(9, gx)
        assertEquals(9, gy)
    }

    @Test
    fun moveCopy_preservesLevelAndBuildTimers() {
        // 移动只改 gridX/gridY：等级、施工时间戳等字段必须原样保留
        val b = BuildingState(
            7, BuildingType.JADE_MINE, 5,
            gridX = 3, gridY = 4, footprintW = 3, footprintH = 3,
            buildStartAt = 123456L, buildDurationMs = 20000L
        )
        val moved = b.copy(gridX = 20, gridY = 30)
        assertEquals(5, moved.level)
        assertEquals(123456L, moved.buildStartAt)
        assertEquals(20000L, moved.buildDurationMs)
        assertEquals(3, moved.footprintW)
        assertEquals(20, moved.gridX)
        assertEquals(30, moved.gridY)
    }

    @Test
    fun buildCompletesToLevelOne() {
        // 新建：施工中 level=0，完成后恰为 Lv.1（回归：曾误变 Lv.2）
        val s = stateWith(b(1, BuildingType.TOWN_HALL, 18, 20))
        s.resources = Resources(5000, 5000, 5000) // fix8 升灵台建造耗灵露 375
        val now = 1_000_000L
        assertTrue(EconomyEngine.startBuild(s, BuildingType.ALTAR, 0, 0, now))
        val built = s.buildings.first { it.type == BuildingType.ALTAR }
        assertEquals(0, built.level)
        assertTrue(built.buildStartAt > 0)
        EconomyEngine.tick(s, now + built.buildDurationMs)
        assertEquals(1, built.level)
        assertEquals(0L, built.buildStartAt)
    }

    @Test
    fun upgradeCompletesToNextLevel() {
        val s = stateWith(b(1, BuildingType.JADE_MINE, 0, 0), b(2, BuildingType.TOWN_HALL, 10, 10).apply { level = 15 }) // v2.0 大殿门控
        s.resources = Resources(5000, 5000, 0)
        val now = 1_000_000L
        assertTrue(EconomyEngine.startUpgrade(s, 1, now))
        val jm = s.buildings.first { it.uid == 1 }
        EconomyEngine.tick(s, now + jm.buildDurationMs)
        assertEquals(2, jm.level)
        assertEquals(0L, jm.buildStartAt)
    }
}
