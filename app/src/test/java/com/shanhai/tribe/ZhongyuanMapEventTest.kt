package com.shanhai.tribe

import com.shanhai.tribe.ui.defense.ZhongyuanMapEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** S19/S20 中元地图事件：鬼影三来源/锚点发射/村民突变/无视频高潮纯逻辑验收 */
class ZhongyuanMapEventTest {

    @Test fun spawnSourceRatio() {
        val by = ZhongyuanMapEvent.SPAWNS.groupBy { it.source }
        assertEquals(8, by[ZhongyuanMapEvent.GhostSource.GROUND]!!.size)
        assertEquals(3, by[ZhongyuanMapEvent.GhostSource.EDGE]!!.size)
        assertEquals(3, by[ZhongyuanMapEvent.GhostSource.MUTANT]!!.size)
        assertEquals(14, ZhongyuanMapEvent.SPAWNS.size)
    }

    @Test fun ghostCountRamp() {
        val amb = 1000f
        // S24：天崩地裂期（<6.5s）无鬼影，九幽变化期才登场爬升
        assertEquals(0, ZhongyuanMapEvent.ghostsAt(2f, amb).size)
        assertEquals(0, ZhongyuanMapEvent.ghostsAt(6.5f, amb).size)
        assertEquals(3, ZhongyuanMapEvent.ghostsAt(7.7f, amb).size)
        assertEquals(6, ZhongyuanMapEvent.ghostsAt(9f, amb).size)
        assertEquals(10, ZhongyuanMapEvent.ghostsAt(10.9f, amb).size)
        assertEquals(11, ZhongyuanMapEvent.ghostsAt(11f, amb).size)
        // S20 无视频：高潮 14 只全在场逼近大殿，散场仍可见不硬切消失
        assertEquals(14, ZhongyuanMapEvent.ghostsAt(12.5f, amb).size)
        assertEquals(14, ZhongyuanMapEvent.ghostsAt(14.9f, amb).size)
    }

    @Test fun ghostEmergesFromGroundNotPopIn() {
        val spawn = ZhongyuanMapEvent.SPAWNS.first()
        assertNull(ZhongyuanMapEvent.ghost(spawn, spawn.atSec - 0.1f, 0f))
        val early = ZhongyuanMapEvent.ghost(spawn, spawn.atSec + 0.15f, 0f)!!
        val full = ZhongyuanMapEvent.ghost(spawn, spawn.atSec + 1.3f, 0f)!!
        assertTrue(early.emerge < 0.35f) // 钻出展开中，非突然完整出现
        assertTrue(full.emerge > 0.95f)
        assertTrue(early.alpha < full.alpha)
        // 出生点即锚点附近（钻出位置与裂隙锚点重合）
        assertTrue(abs(early.gx - spawn.gx) < 1.2f && abs(early.gy - spawn.gy) < 1.2f)
    }

    @Test fun edgeGhostFliesInFromMapEdge() {
        val spawn = ZhongyuanMapEvent.SPAWNS.first {
            it.source == ZhongyuanMapEvent.GhostSource.EDGE
        }
        val early = ZhongyuanMapEvent.ghost(spawn, spawn.atSec + 0.3f, 0f)!!
        val late = ZhongyuanMapEvent.ghost(spawn, spawn.atSec + 3f, 0f)!!
        // 自地图边缘向基地中心移动，离地飞行
        assertTrue(abs(late.gx - 29.5f) < abs(early.gx - 29.5f))
        assertTrue(late.lift > 1f)
    }

    @Test fun mutantInheritsVillagerPosition() {
        val amb = 1234.5f
        for ((i, at) in ZhongyuanMapEvent.TRANSFORM_AT.withIndex()) {
            val vBefore = ZhongyuanMapEvent.villager(i, amb, at - 0.5f)
            val spawn = ZhongyuanMapEvent.SPAWNS.first {
                it.source == ZhongyuanMapEvent.GhostSource.MUTANT && it.villagerIndex == i
            }
            val g = ZhongyuanMapEvent.ghost(spawn, at + 0.4f, amb)!!
            // 同坐标（游荡偏移尚小），变身前后不跳位
            assertTrue(abs(g.gx - vBefore.gx) < 1.6f && abs(g.gy - vBefore.gy) < 1.6f)
            // 村民本体随突变淡出、鬼影显现，短暂重叠
            val vMid = ZhongyuanMapEvent.villager(i, amb, at + 0.55f)
            assertTrue(vMid.transform in 0.2f..0.8f)
            assertTrue(vMid.alpha > 0.05f && g.alpha > 0.05f)
            val vAfter = ZhongyuanMapEvent.villager(i, amb, at + 1.4f)
            assertTrue(vAfter.alpha < 0.05f)
        }
        // 村民 3 不突变
        assertEquals(0f, ZhongyuanMapEvent.villager(3, amb, 10f).transform, 0.001f)
    }

    @Test fun villagerAmbientAndRecover() {
        // 平时游走位置随时间变化、始终在基地环路内
        val p0 = ZhongyuanMapEvent.villager(0, 100f, null)
        val p1 = ZhongyuanMapEvent.villager(0, 116f, null)
        assertTrue(abs(p0.gx - p1.gx) + abs(p0.gy - p1.gy) > 0.5f)
        assertTrue(p0.alpha == 1f && p0.transform == 0f)
        // 战后恢复：征兆结束（null）村民完整回来
        val rec = ZhongyuanMapEvent.villager(0, 200f, null)
        assertTrue(rec.alpha == 1f && rec.transform == 0f)
        // 地震期 alert
        assertTrue(ZhongyuanMapEvent.villager(0, 100f, 1.5f).alert > 0.8f)
    }

    @Test fun anchorsCoverFourTypesAndStagger() {
        val anchors = ZhongyuanMapEvent.anchors(listOf(28 to 28, 33 to 30, 25 to 34))
        val types = anchors.map { it.type }.toSet()
        assertEquals(ZhongyuanMapEvent.AnchorType.values().toSet(), types)
        // 建筑阴影锚点在建筑背侧
        val shadow = anchors.first { it.type == ZhongyuanMapEvent.AnchorType.BUILDING_SHADOW }
        assertTrue(shadow.gx <= 32f && shadow.gy <= 33f)
        // S24：锚点九幽期才激活（天崩地裂期无鬼火），错开爬升
        val acts = anchors.map { it.activationSec }
        assertTrue(acts.min() >= 6.5f && acts.max() > 8f)
        val late = anchors.maxByOrNull { it.activationSec }!!
        assertEquals(0f, ZhongyuanMapEvent.anchorIntensity(late, 6f), 0.001f)
        assertTrue(ZhongyuanMapEvent.anchorIntensity(late, 12f) > 0.5f)
    }

    @Test fun particlesOnlyFromAnchors() {
        val anchors = ZhongyuanMapEvent.anchors(listOf(28 to 28, 33 to 30))
        // 天崩地裂期无锚点激活 → 无鬼火粒子（无凭空出现）
        assertTrue(ZhongyuanMapEvent.anchoredParticles(anchors, 6f).isEmpty())
        val ps = ZhongyuanMapEvent.anchoredParticles(anchors, 10f)
        assertTrue(ps.isNotEmpty())
        assertTrue(ps.size <= 160)
        // 每颗粒子都源自某个锚点且在其附近（纸钱扑镜可飘远至 ~4 格）
        for (p in ps) {
            assertTrue(anchors.contains(p.anchor))
            assertTrue(abs(p.gx - p.anchor.gx) < 4.5f && abs(p.gy - p.anchor.gy) < 4.5f)
            assertTrue(p.alpha in 0f..1f)
        }
        // 纸钱只从坟地/祭坛锚点产生
        assertTrue(ps.filter { it.kind == 1 }
            .all { it.anchor.type == ZhongyuanMapEvent.AnchorType.GRAVE })
        // S20 无视频：高潮锚点全开粒子峰值，散场稍退仍有
        assertTrue(ZhongyuanMapEvent.anchoredParticles(anchors, 12.5f).isNotEmpty())
        assertTrue(ZhongyuanMapEvent.anchoredParticles(anchors, 14.9f).isNotEmpty())
        assertTrue(ZhongyuanMapEvent.anchoredParticles(anchors, 12.5f).size <= 200)
    }

    @Test fun ghostDepthForYSort() {
        val amb = 500f
        val ghosts = ZhongyuanMapEvent.ghostsAt(10f, amb)
        assertTrue(ghosts.isNotEmpty())
        for (g in ghosts) assertEquals(g.gx + g.gy, g.depth, 0.001f)
        // 北侧鬼影深度小于南侧建筑（会被建筑遮挡），南侧鬼影深度更大
        val north = ghosts.minByOrNull { it.depth }!!
        val south = ghosts.maxByOrNull { it.depth }!!
        assertTrue(north.depth < 59f && south.depth > north.depth)
        assertNotNull(ghosts.firstOrNull { it.spawn.source == ZhongyuanMapEvent.GhostSource.EDGE })
    }

    @Test fun siegeConvergesToHallThenDisperses() {
        val amb = 777f
        fun avgDist(t: Float) = ZhongyuanMapEvent.ghostsAt(t, amb)
            .map { kotlin.math.hypot(it.gx - 29.5f, it.gy - 29.5f) }.average()
        // 高潮逼近大殿：13.2s 平均距离明显小于九幽扩散期 10.5s
        assertTrue(avgDist(13.2f) < avgDist(10.5f) - 1.0)
        assertTrue(avgDist(13.2f) < 11.0) // 围城圈内
        // 散场向外散开
        assertTrue(avgDist(15f) > avgDist(13.2f))
        // 锚点高潮全开、散场稍退不消失
        val anchors = ZhongyuanMapEvent.anchors(listOf(28 to 28, 33 to 30))
        assertTrue(anchors.all { ZhongyuanMapEvent.anchorIntensity(it, 12.5f) > 0.9f })
        assertTrue(anchors.all { ZhongyuanMapEvent.anchorIntensity(it, 15f) in 0.4f..0.7f })
    }
}
