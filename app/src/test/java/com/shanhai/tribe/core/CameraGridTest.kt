package com.shanhai.tribe.core

import androidx.compose.ui.geometry.Offset
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.render.Camera
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.panDeltaForScreenDrag
import androidx.compose.ui.geometry.Rect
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
        // pan 上限 = zoom*(设计半宽 + 过卷 - 可见半宽)，可见中心不越出设计世界+过卷
        assertEquals(2.5f * (1200f + Camera.OVERSCROLL - 2400f / 5f), c.pan.x, 0.001f)
        assertEquals(-2.5f * (675f + Camera.OVERSCROLL - 1350f / 5f), c.pan.y, 0.001f)
    }

    @Test
    fun cameraClamp_maxZoom_reachesEdges() {
        // 最大缩放 5 倍：可见中心可达设计世界边缘（看建筑细节时能拖到角落）
        val c = Camera(5f, Offset(99999f, 0f)).clamped(3600f, 2025f, 0.8f, 5f)
        val centerX = 1800f - c.pan.x / c.zoom
        assertTrue(centerX <= 3600f / 10f + 0.01f)
    }

    @Test
    fun cameraClamp_zoomBelowOne_onlyOverscrollPan() {
        val c = Camera(0.5f, Offset(500f, 300f)).clamped(2400f, 1350f, 0.5f, 2.5f)
        assertEquals(0.5f, c.zoom, 0.001f)
        assertEquals(0.5f * Camera.OVERSCROLL, c.pan.x, 0.001f)
        assertEquals(0.5f * Camera.OVERSCROLL, c.pan.y, 0.001f)
    }

    @Test
    fun cameraClamp_minZoom() {
        val c = Camera(0.1f, Offset.Zero).clamped(2400f, 1350f, 0.5f, 2.5f)
        assertEquals(0.5f, c.zoom, 0.001f)
    }

    @Test
    fun cameraZoomRange_matchesUserScreenshots() {
        // 用户截图锁定：缩小端空地菱形约占屏宽 53.6%，放大端大殿约占屏宽 69.6%
        assertEquals(0.84f, GameConfig.CAM_ZOOM_MIN, 0.001f)
        assertEquals(15f, GameConfig.CAM_ZOOM_MAX, 0.001f)
        val lo = Camera(0.1f, Offset.Zero)
            .clamped(GameConfig.BASE_W, GameConfig.BASE_H, GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
        val hi = Camera(99f, Offset.Zero)
            .clamped(GameConfig.BASE_W, GameConfig.BASE_H, GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
        assertEquals(GameConfig.CAM_ZOOM_MIN, lo.zoom, 0.001f)
        assertEquals(GameConfig.CAM_ZOOM_MAX, hi.zoom, 0.001f)
    }

    @Test
    fun panDrag_screenPixelsOneToOne_atMinAndMaxZoom() {
        // 手指移动 300×-120 屏幕像素：最小/最大缩放下画面屏幕位移都应等于手指位移
        val vp = Viewport.create(2400f, 1080f)
        val finger = Offset(300f, -120f)
        val delta = vp.panDeltaForScreenDrag(finger, GameConfig.BASE_W, GameConfig.BASE_H)
        val k = vp.scale * vp.fit(GameConfig.BASE_W, GameConfig.BASE_H).scale
        for (zoom in listOf(GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)) {
            // pan 在缩放变换之外：屏幕位移 = k × pan 增量，与 zoom 无关
            assertTrue(zoom > 0f)
            assertEquals(finger.x, delta.x * k, 0.01f)
            assertEquals(finger.y, delta.y * k, 0.01f)
        }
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

    @Test
    fun cameraClampToPlateBounds_neverExposesBlackEdge() {
        // fix6 整张底图：任意拖动后可见矩形不出底图边界
        val bounds = Rect(-1218f, -527f, 4834f, 2411f)
        for (zoom in listOf(0.84f, 1.5f, 15f)) {
            val visW = 5300f / zoom * 0.84f
            val visH = 2411f / zoom * 0.84f
            val c = Camera(zoom, Offset(999999f, -999999f)).clampedToBounds(
                GameConfig.BASE_W, GameConfig.BASE_H,
                GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX, bounds, visW, visH
            )
            val cx = GameConfig.BASE_W / 2f - c.pan.x / c.zoom
            val cy = GameConfig.BASE_H / 2f - c.pan.y / c.zoom
            assertTrue(cx - visW / 2f >= bounds.left - 0.01f)
            assertTrue(cx + visW / 2f <= bounds.right + 0.01f)
            assertTrue(cy - visH / 2f >= bounds.top - 0.01f)
            assertTrue(cy + visH / 2f <= bounds.bottom + 0.01f)
        }
    }
}
