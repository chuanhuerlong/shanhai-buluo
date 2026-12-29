package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PendingBuilding
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.ResourceType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix16：①城墙连续放置跟手吸附+方向记忆（拐弯后沿新方向续放）；
 * ②同等级城墙在建造页/详情页合并计数；③城墙建模单独实测对齐
 * （墙体底面中心锚点、gx 向镜像、平台外沿按比例）。
 */
class Fix16Test {

    private var uid = 16000
    private fun rich(hallLevel: Int = 5): PlayerState {
        val s = SaveManager.newGame()
        s.resources = Resources(999_999, 999_999, 999_999)
        s.obstacles.clear()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = hallLevel
        return s
    }

    private fun addWall(s: PlayerState, gx: Int, gy: Int, level: Int = 1): BuildingState {
        val b = BuildingState(
            uid++, BuildingType.WALL, level,
            gridX = gx, gridY = gy, footprintW = 1, footprintH = 1
        )
        s.buildings.add(b)
        return b
    }

    // ---------- ① 跟手吸附 + 方向记忆 ----------

    @Test
    fun place_drag_target_preserves_grab_offset_no_jump() {
        // 按住预览边缘（抓取点偏离中心）拖动：手指不动预览不动（不跳格）
        assertEquals(
            10 to 10,
            EconomyEngine.placeDragTarget(10, 10, 10.4f, 9.8f, 10.4f, 9.8f, 1, 1)
        )
        // 手指移动 (+2,-1) 格，预览同量移动到任意方向相邻格（拐弯）
        assertEquals(
            12 to 9,
            EconomyEngine.placeDragTarget(10, 10, 10.4f, 9.8f, 12.4f, 8.8f, 1, 1)
        )
        // 手指移到西北，预览跟到西北（任意方向，不限单方向）
        assertEquals(
            7 to 7,
            EconomyEngine.placeDragTarget(10, 10, 10.4f, 9.8f, 7.4f, 6.8f, 1, 1)
        )
        // 大建筑同样保留偏移（4×4 中心在左上格 +1.5）
        assertEquals(
            12 to 11,
            EconomyEngine.placeDragTarget(10, 10, 12.9f, 10.2f, 14.9f, 11.2f, 4, 4)
        )
    }

    @Test
    fun wall_direction_from_preview_movement() {
        // 拐弯：预览向北移 → 方向北；向西移 → 方向西
        assertEquals(0 to -1, EconomyEngine.wallDirection(10, 10, 10, 8, 1, 0))
        assertEquals(-1 to 0, EconomyEngine.wallDirection(10, 8, 7, 8, 0, -1))
        // 对角位移取主轴
        assertEquals(1 to 0, EconomyEngine.wallDirection(10, 10, 13, 11, 0, 1))
        assertEquals(0 to 1, EconomyEngine.wallDirection(10, 10, 11, 13, 1, 0))
        // 未移动保持原方向
        assertEquals(0 to -1, EconomyEngine.wallDirection(10, 10, 10, 10, 0, -1))
    }

    @Test
    fun next_wall_spot_follows_remembered_direction() {
        val s = rich()
        addWall(s, 10, 10)
        // 方向北/西/南时下一段沿该方向，不再固定东向
        assertEquals(10 to 9, EconomyEngine.nextWallSpot(s, 10, 10, 0, -1))
        assertEquals(9 to 10, EconomyEngine.nextWallSpot(s, 10, 10, -1, 0))
        assertEquals(10 to 11, EconomyEngine.nextWallSpot(s, 10, 10, 0, 1))
        assertEquals(11 to 10, EconomyEngine.nextWallSpot(s, 10, 10, 1, 0))
        // 方向格被占：顺时针拐弯（北向被占先试东），不回头
        addWall(s, 10, 9)
        assertEquals(11 to 10, EconomyEngine.nextWallSpot(s, 10, 10, 0, -1))
    }

    @Test
    fun wall_chain_turns_and_continues_new_direction() {
        val s = rich()
        // 先向东连放 3 段，再拐弯向北连放：每段落点由方向记忆决定
        var dir = 1 to 0
        var spot = 20 to 20
        val placed = mutableListOf<Pair<Int, Int>>()
        repeat(3) {
            assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, spot.first, spot.second, 1000L))
            placed.add(spot)
            spot = EconomyEngine.nextWallSpot(s, spot.first, spot.second, dir.first, dir.second)!!
        }
        // 用户拖预览拐弯向北（方向更新），放下后沿北续放
        dir = EconomyEngine.wallDirection(spot.first, spot.second, spot.first, spot.second - 1, dir.first, dir.second)
        assertEquals(0 to -1, dir)
        spot = spot.first to spot.second - 1
        repeat(3) {
            assertTrue(EconomyEngine.startBuild(s, BuildingType.WALL, spot.first, spot.second, 1000L))
            placed.add(spot)
            spot = EconomyEngine.nextWallSpot(s, spot.first, spot.second, dir.first, dir.second)!!
        }
        assertEquals(
            listOf(20 to 20, 21 to 20, 22 to 20, 23 to 19, 23 to 18, 23 to 17),
            placed
        )
        // 资源/上限自动停止口径保留（fix15）
        assertTrue(EconomyEngine.canContinueWall(s))
    }

    // ---------- ② 同等级城墙合并计数 ----------

    @Test
    fun build_panel_merges_same_level_walls() {
        val s = rich(hallLevel = 5)
        val lv1 = (0 until 5).map { addWall(s, 40 + it, 40, level = 1) }
        repeat(3) { addWall(s, 40 + it, 42, level = 2) }
        addWall(s, 40, 44, level = 3)
        val wallUpgrades = EconomyEngine.buildPanelEntries(s)
            .filter { it.type == BuildingType.WALL && it.isUpgrade }
        // 9 段墙只占 3 栏（按等级合并），计数 5/3/1
        assertEquals(3, wallUpgrades.size)
        assertEquals(listOf(1, 2, 3), wallUpgrades.map { it.fromLevel })
        assertEquals(listOf(5, 3, 1), wallUpgrades.map { it.count })
        // 代表 uid 为该等级其中一段（最小 uid），耗材为单段升级价
        assertEquals(lv1.minOf { it.uid }, wallUpgrades[0].upgradeUid)
        assertEquals(
            EconomyEngine.upgradeCost(BuildingType.WALL, 1), wallUpgrades[0].cost
        )
        assertEquals(0, wallUpgrades[0].timeSec)
        // 筛选同时作用于合并条目（城墙耗灵木）
        assertEquals(
            3,
            EconomyEngine.buildPanelEntries(s, ResourceType.WOOD)
                .count { it.type == BuildingType.WALL && it.isUpgrade }
        )
        assertEquals(
            0,
            EconomyEngine.buildPanelEntries(s, ResourceType.DEW)
                .count { it.type == BuildingType.WALL && it.isUpgrade }
        )
        // 点击升级其中一段（二次确认信息口径保留 fix15），计数随之迁移
        val rep = wallUpgrades[0].upgradeUid!!
        val info = EconomyEngine.upgradeConfirm(s, rep)!!
        assertEquals(1, info.fromLevel)
        assertEquals(2, info.toLevel)
        assertEquals(0, info.timeSec)
        assertTrue(EconomyEngine.startUpgrade(s, rep, 2000L))
        val after = EconomyEngine.buildPanelEntries(s)
            .filter { it.type == BuildingType.WALL && it.isUpgrade }
        assertEquals(listOf(4, 4, 1), after.map { it.count })
    }

    @Test
    fun pending_walls_and_detail_counts_merge_by_level() {
        val s = rich()
        repeat(4) { s.pendingBuildings.add(PendingBuilding(BuildingType.WALL, 2)) }
        s.pendingBuildings.add(PendingBuilding(BuildingType.QINGLUAN_TOWER, 3))
        repeat(2) { s.pendingBuildings.add(PendingBuilding(BuildingType.WALL, 5)) }
        val groups = EconomyEngine.pendingBuildGroups(s)
        // 7 件待放置合并为 3 条：Lv.2 城墙 ×4 / 青鸾塔 / Lv.5 城墙 ×2
        assertEquals(3, groups.size)
        assertEquals(4, groups[0].count)
        assertEquals(2, groups[0].level)
        assertEquals(0, groups[0].index)
        assertEquals(BuildingType.QINGLUAN_TOWER, groups[1].type)
        assertEquals(1, groups[1].count)
        assertEquals(2, groups[2].count)
        assertEquals(5, groups[2].level)

        // 详情页合并计数：已放置城墙按等级分布
        repeat(3) { addWall(s, 50 + it, 50, level = 1) }
        repeat(2) { addWall(s, 50 + it, 52, level = 4) }
        assertEquals(mapOf(1 to 3, 4 to 2), EconomyEngine.wallLevelCounts(s))
    }

    // ---------- ③ 城墙建模对齐 ----------

    @Test
    fun wall_art_anchor_is_wall_body_center() {
        // 城墙单独实测：石板宽 488/512，锚点=墙体底面中心 (214,264)/512
        val align = GameConfig.artAlign("chengqiang")
        assertEquals(488f / 512f, align.baseWidthFrac, 0.001f)
        assertEquals(214f / 512f, align.centerXFrac, 0.001f)
        assertEquals(264f / 512f, align.baseCenterFrac, 0.001f)
        // 1×1 占地菱形宽 48：整图东移约 4.1、下移约 12.4 世界单位，
        // 使墙体底面中心与占地中心重合（旧口径墙体偏西北、东南空石板）
        val draw = GameConfig.buildingArtDraw("chengqiang", 48f)
        assertEquals(50.36f, draw.artW, 0.05f)
        assertEquals(4.13f, draw.dx, 0.05f)
        assertEquals(12.39f, draw.dy, 0.05f)
        assertEquals(0.5f, align.centerXFrac + draw.dx / draw.artW, 0.001f)
        assertEquals(
            48f / 4f + draw.dy, (1f - align.baseCenterFrac) * draw.artW, 0.01f
        )
        // 其余建筑横向不平移（锚点在图中心）
        assertEquals(0f, GameConfig.buildingArtDraw("shouying", 192f).dx, 0.001f)
    }

    @Test
    fun wall_flip_by_chain_axis() {
        // 沿 gx 相接 → 镜像（素材长轴沿 gy）；沿 gy 相接 → 原方向
        val gxChain = setOf(10 to 10, 11 to 10, 12 to 10)
        assertTrue(GameConfig.wallFlipX(gxChain, 11, 10))
        val gyChain = setOf(10 to 10, 10 to 11, 10 to 12)
        assertFalse(GameConfig.wallFlipX(gyChain, 10, 11))
        // 拐角段（两向都有邻居）与孤段用原方向
        val corner = setOf(10 to 10, 11 to 10, 10 to 11)
        assertFalse(GameConfig.wallFlipX(corner, 10, 10))
        assertFalse(GameConfig.wallFlipX(setOf(10 to 10), 10, 10))
    }

    @Test
    fun slab_overhang_scales_with_footprint() {
        // 城墙 1×1 半宽 24：外沿约 1.7（旧固定 7 宽出占地 29%）
        val (wx, wy) = GameConfig.slabOverhang(24f)
        assertEquals(1.68f, wx, 0.01f)
        assertEquals(0.84f, wy, 0.01f)
        // 大建筑接近旧外沿（上限 7）
        assertEquals(6.72f, GameConfig.slabOverhang(96f).first, 0.01f)
        assertEquals(7f, GameConfig.slabOverhang(192f).first, 0.01f)
    }
}
