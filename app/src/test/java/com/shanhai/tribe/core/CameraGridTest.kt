package com.shanhai.tribe.core

import androidx.compose.ui.geometry.Offset
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.render.Camera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraGridTest {

    @Test
    fun gridToWorld_roundTrip() {
        for ((gx, gy) in listOf(0 to 0, 39 to 39, 18 to 20, 7 to 29)) {
            val (wx, wy) = GameConfig.gridToWorld(gx, gy)
            val (gxf, gyf) = GameConfig.worldToGridF(wx, wy)
            assertEquals(gx.toFloat(), gxf, 0.001f)
            assertEquals(gy.toFloat(), gyf, 0.001f)
        }
    }

    @Test
    fun gridToWorld_neighborOffsets() {
        // 相邻格中心沿世界 x 轴偏移半格宽、沿 y 轴偏移半格高
        val (x0, y0) = GameConfig.gridToWorld(5, 5)
        val (x1, y1) = GameConfig.gridToWorld(6, 5)
        assertEquals(GameConfig.TILE_W / 2f, x1 - x0, 0.001f)
        assertEquals(GameConfig.TILE_H / 2f, y1 - y0, 0.001f)
    }

    @Test
    fun cameraClamp_zoomRange() {
        val c = Camera(9f, Offset(9999f, -9999f)).clamped(2400f, 1350f, 0.5f, 2.5f)
        assertEquals(2.5f, c.zoom, 0.001f)
        // z>=1 时 pan 钳制在 ±design/2*(1-1/z)
        assertEquals(2400f / 2f * (1f - 1f / 2.5f), c.pan.x, 0.001f)
        assertEquals(-1350f / 2f * (1f - 1f / 2.5f), c.pan.y, 0.001f)
    }

    @Test
    fun cameraClamp_zoomBelowOne_forcesZeroPan() {
        val c = Camera(0.5f, Offset(500f, 300f)).clamped(2400f, 1350f, 0.5f, 2.5f)
        assertEquals(0.5f, c.zoom, 0.001f)
        assertEquals(Offset.Zero, c.pan)
    }

    @Test
    fun cameraClamp_minZoom() {
        val c = Camera(0.1f, Offset.Zero).clamped(2400f, 1350f, 0.5f, 2.5f)
        assertEquals(0.5f, c.zoom, 0.001f)
    }

    @Test
    fun footprintAndPlacement() {
        assertEquals(4 to 4, GameConfig.footprint(com.shanhai.tribe.core.model.BuildingType.TOWN_HALL))
        assertEquals(4 to 3, GameConfig.footprint(com.shanhai.tribe.core.model.BuildingType.BEAST_NEST))
        assertEquals(2 to 2, GameConfig.footprint(com.shanhai.tribe.core.model.BuildingType.QINGLUAN_TOWER))
        assertEquals(3 to 3, GameConfig.footprint(com.shanhai.tribe.core.model.BuildingType.JADE_MINE))
    }

    @Test
    fun rectsOverlap_basic() {
        assertTrue(GameConfig.rectsOverlap(0, 0, 3, 3, 2, 2, 3, 3))
        assertTrue(!GameConfig.rectsOverlap(0, 0, 2, 2, 2, 0, 2, 2))
        assertTrue(!GameConfig.rectsOverlap(0, 0, 2, 2, 0, 2, 2, 2))
    }
}
