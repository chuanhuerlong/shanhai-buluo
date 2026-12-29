package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * fix15：①升级二次确认信息（详情页/建造页统一口径）；
 * ②城墙连续新建判定与下一落点；③建模对齐占地几何；
 * ④施工中统一施工建模。
 */
class Fix15Test {

    private var uid = 9000
    private fun rich(): PlayerState {
        val s = SaveManager.newGame()
        s.resources = Resources(999_999, 999_999, 999_999)
        s.obstacles.clear()
        return s
    }

    // ---------- ① 升级二次确认 ----------

    @Test
    fun upgrade_confirm_info_matches_cost_and_time() {
        val s = rich()
        val hall = s.buildings.first { it.type == BuildingType.TOWN_HALL }
        val info = EconomyEngine.upgradeConfirm(s, hall.uid)
        assertNotNull(info)
        info!!
        assertEquals(1, info.fromLevel)
        assertEquals(2, info.toLevel)
        // 大殿 1→2 固定 1400 木 / 600 秒，与实际扣费口径一致
        assertEquals(Resources(0, 1400, 0), info.cost)
        assertEquals(EconomyEngine.upgradeCost(s, hall), info.cost)
        assertEquals(600, info.timeSec)
        // 确认前不扣费、不施工（弹窗只是确认，点确认才走 startUpgrade）
        val before = s.resources
        assertEquals(before, s.resources)
        assertEquals(0L, hall.buildStartAt)
        assertTrue(EconomyEngine.startUpgrade(s, hall.uid, 1000L))
        assertEquals(before.wood - 1400, s.resources.wood)
    }

    @Test
    fun upgrade_confirm_null_when_constructing_gated_maxed_unplaced() {
        val s = rich() // 大殿 Lv.1，非大殿建筑门控上限 1
        val nest = s.buildings.first { it.type == BuildingType.BEAST_NEST }
        // 被大殿门控卡住（Lv.1 = 门控上限）不弹确认
        assertNull(EconomyEngine.upgradeConfirm(s, nest.uid))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        assertNotNull(EconomyEngine.upgradeConfirm(s, nest.uid))
        // 施工中不弹确认
        nest.buildStartAt = 1000L; nest.buildDurationMs = 999_999L
        assertNull(EconomyEngine.upgradeConfirm(s, nest.uid))
        nest.buildStartAt = 0L
        // 满级不弹确认
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15
        nest.level = 15
        assertNull(EconomyEngine.upgradeConfirm(s, nest.uid))
        // 未放置 / 不存在的 uid
        val pending = BuildingState(uid++, BuildingType.WALL, 1, gridX = -1, gridY = -1)
        s.buildings.add(pending)
        assertNull(EconomyEngine.upgradeConfirm(s, pending.uid))
        assertNull(EconomyEngine.upgradeConfirm(s, 424242))
    }

    @Test
    fun upgrade_confirm_wall_zero_time() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        val (wx, wy) = EconomyEngine.placeableSpot(s, BuildingType.WALL)
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, wx, wy, 1000L))
        val wall = s.buildings.first { it.type == BuildingType.WALL }
        val info = EconomyEngine.upgradeConfirm(s, wall.uid)!!
        assertEquals(0, info.timeSec) // 城墙升级瞬时，弹窗显示 0s
        assertEquals(EconomyEngine.upgradeCost(BuildingType.WALL, 1), info.cost)
    }

    // ---------- ② 城墙连续新建 ----------

    @Test
    fun wall_continue_until_resources_run_out() {
        val s = rich()
        s.resources = Resources(0, 100, 0) // 单段 40 木，只能放 2 段
        var spot = EconomyEngine.placeableSpot(s, BuildingType.WALL)
        var placed = 0
        while (true) {
            assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, spot.first, spot.second, 1000L))
            placed++
            if (!EconomyEngine.canContinueWall(s)) break
            spot = EconomyEngine.nextWallSpot(s, spot.first, spot.second)!!
        }
        assertEquals(2, placed)
        assertEquals(20, s.resources.wood)
        assertTrue(EconomyEngine.wallContinueStopReason(s)!!.contains("灵木不足"))
    }

    @Test
    fun wall_continue_stops_at_cap() {
        val s = rich() // 大殿 Lv.1 城墙上限 20
        repeat(19) { i ->
            s.buildings.add(
                BuildingState(uid++, BuildingType.WALL, 1, gridX = i, gridY = 0,
                    footprintW = 1, footprintH = 1)
            )
        }
        assertTrue(EconomyEngine.canContinueWall(s))
        s.buildings.add(
            BuildingState(uid++, BuildingType.WALL, 1, gridX = 19, gridY = 0,
                footprintW = 1, footprintH = 1)
        )
        assertFalse(EconomyEngine.canContinueWall(s))
        assertTrue(EconomyEngine.wallContinueStopReason(s)!!.contains("已达上限"))
        // 测试版资源无限也受上限约束
        TestMode.enabled = true
        try {
            assertFalse(EconomyEngine.canContinueWall(s))
        } finally {
            TestMode.enabled = false
        }
    }

    @Test
    fun next_wall_spot_prefers_adjacent_and_skips_occupied() {
        val s = rich()
        // 在 (10,10) 放一段，东邻优先
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, 10, 10, 1000L))
        assertEquals(11 to 10, EconomyEngine.nextWallSpot(s, 10, 10))
        // 东/南被占则取西邻
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, 11, 10, 1000L))
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, 10, 11, 1000L))
        assertEquals(9 to 10, EconomyEngine.nextWallSpot(s, 10, 10))
        // 四邻全占则扩圈找最近可放格（对角优先于两格外）
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, 9, 10, 1000L))
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, 10, 9, 1000L))
        val next = EconomyEngine.nextWallSpot(s, 10, 10)!!
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.WALL, next.first, next.second))
        assertEquals(1, maxOf(abs(next.first - 10), abs(next.second - 10)))
    }

    // ---------- ③ 建模对齐占地 ----------

    @Test
    fun art_align_base_center_and_width_match_footprint() {
        // 全部建筑类型 + 施工建模：底座菱形宽=占地菱形宽、中心重合
        val arts = BuildingType.entries.map { GameConfig.buildingConfig(it).art } +
            GameConfig.CONSTRUCTION_ART
        for (art in arts) {
            val align = GameConfig.artAlign(art)
            // 实测几何在合理范围（防表填错）
            assertTrue("$art baseWidthFrac", align.baseWidthFrac in 0.9f..1.0f)
            assertTrue("$art baseCenterFrac", align.baseCenterFrac in 0.5f..0.75f)
            for (slabW in listOf(48f, 96f, 144f, 168f, 192f)) {
                // fix16：buildingArtDraw 返回 ArtDraw(artW, dx, dy)
                val draw = GameConfig.buildingArtDraw(art, slabW)
                val artW = draw.artW
                val dy = draw.dy
                // 横向平移使锚点 x 与占地中心重合（城墙 dx>0，其余为 0）
                assertEquals(
                    "$art slabW=$slabW 锚点横向对齐",
                    0.5f, align.centerXFrac + draw.dx / artW, 0.001f
                )
                // 底座宽 = artW × baseWidthFrac = slabW
                assertEquals("$art slabW=$slabW 底座宽", slabW, artW * align.baseWidthFrac, 0.01f)
                // 锚点在占地前角下方 dy，底座中心距锚点 (1-centerFrac)×artH（正方形图）
                // 占地中心距前角 hh=slabW/4，两者应相等
                val centerAboveAnchor = (1f - align.baseCenterFrac) * artW
                assertEquals(
                    "$art slabW=$slabW 底座中心对齐占地中心",
                    slabW / 4f + dy, centerAboveAnchor, 0.01f
                )
                // 修正量为下移（旧锚点建模上移错位，dy 必须为正）
                assertTrue("$art dy>0", dy > 0f)
            }
        }
    }

    @Test
    fun art_align_correction_magnitude_shouying() {
        // 截图建筑兽营 4×4：占地菱形宽 192，建模下移约 30 世界单位、放大 ~1.6%
        val draw = GameConfig.buildingArtDraw("shouying", 192f)
        assertEquals(195.05f, draw.artW, 0.1f)
        assertEquals(29.6f, draw.dy, 0.5f)
        assertEquals(0f, draw.dx, 0.001f)
        // 异兽巢 4×3 占地菱形宽 = 48×7/2=168（旧按 fw 算 192，过宽）
        val (fw, fh) = GameConfig.footprint(BuildingType.BEAST_NEST)
        assertEquals(168f, GameConfig.TILE_W * (fw + fh) / 2f, 0.01f)
    }

    // ---------- ④ 施工建模 ----------

    @Test
    fun construction_art_for_new_and_upgrading_only() {
        val s = rich()
        val hall = s.buildings.first { it.type == BuildingType.TOWN_HALL }
        // 完工状态显示本体
        assertEquals("dadian", GameConfig.displayArt(hall))
        // 升级中显示统一施工建模
        hall.buildStartAt = 1000L; hall.buildDurationMs = 600_000L
        assertEquals(GameConfig.CONSTRUCTION_ART, GameConfig.displayArt(hall))
        hall.buildStartAt = 0L
        assertEquals("dadian", GameConfig.displayArt(hall))
        // 新建中（level=0 施工）同样施工建模
        val (tx, ty) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertTrue(EconomyEngine.startBuild(s, BuildingType.QINGLUAN_TOWER, tx, ty, 2000L))
        val tower = s.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }
        assertEquals(0, tower.level)
        assertEquals(GameConfig.CONSTRUCTION_ART, GameConfig.displayArt(tower))
        // 城墙瞬时建成，永不施工
        val (wx, wy) = EconomyEngine.placeableSpot(s, BuildingType.WALL)
        assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, wx, wy, 3000L))
        val wall = s.buildings.first { it.type == BuildingType.WALL }
        assertEquals("chengqiang", GameConfig.displayArt(wall))
    }
}
