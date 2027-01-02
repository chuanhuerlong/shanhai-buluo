package com.shanhai.tribe

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.engine.DefenseClock
import com.shanhai.tribe.ui.defense.FestivalEnvironment
import com.shanhai.tribe.ui.defense.ZhongyuanMapEvent
import com.shanhai.tribe.ui.defense.ZhongyuanTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S20 中元无视频全程地图事件：状态机/时序/注册表验收 */
class FestivalEnvironmentTest {

    @Test fun onlyZhongyuanRegisteredOthersKeepVideo() {
        assertNotNull(FestivalEnvironment.configFor("zhongyuan"))
        for (id in listOf("yuanxiao", "qingming", "duanwu", "qixi",
            "zhongqiu", "chongyang", "dongzhi", "chuxi", "putong")) {
            assertNull(id, FestivalEnvironment.configFor(id))
        }
    }

    @Test fun phaseTimelineSegments() {
        val p0 = FestivalEnvironment.phase(0f)
        assertEquals(0f, p0.tone, 0.001f)
        assertEquals(0f, p0.ground, 0.001f)
        assertEquals(0f, p0.particle, 0.001f) // S24 天崩地裂期无鬼火

        val p2 = FestivalEnvironment.phase(2f) // 天崩地裂中：无黑化无异象
        assertEquals(0f, p2.tone, 0.001f)
        assertEquals(0f, p2.decor, 0.001f)
        assertEquals(0f, p2.fog, 0.001f)
        assertEquals(0f, p2.particle, 0.001f)

        val p7 = FestivalEnvironment.phase(9f) // 九幽炼狱变化期
        assertTrue(p7.ground > 0.6f)
        assertEquals(0f, p7.backdrop, 0.001f) // S18 拆帧远景停用恒 0
        assertTrue(p7.decor > 0f)
        assertEquals(0f, p7.pulse, 0.001f)

        val p11 = FestivalEnvironment.phase(11f) // T-4 百鬼围城高潮，各层近峰值不退场
        assertTrue(p11.decor > 0.9f)
        assertTrue(p11.ground > 0.9f)
        assertTrue(p11.pulse > 0f)

        val p13 = FestivalEnvironment.phase(13f) // 高潮峰值
        assertTrue(p13.particle > 0.95f && p13.fog > 0.95f)

        val p15 = FestivalEnvironment.phase(15f) // 散场稍退但不消失（无硬切）
        assertTrue(p15.particle in 0.5f..0.8f)
        assertTrue(p15.fog in 0.5f..0.8f)
    }

    @Test fun phaseMonotonicNoHardCut() {
        var prev = FestivalEnvironment.phase(0f)
        var t = 0.1f
        while (t <= 15f) {
            val p = FestivalEnvironment.phase(t)
            // 各层单步增量小（无硬切跳变；散场回落亦平滑）
            for ((a, b) in listOf(prev.tone to p.tone,
                prev.fog to p.fog, prev.particle to p.particle)) {
                assertTrue("jump t=$t", kotlin.math.abs(b - a) < 0.08f)
            }
            // 地面/装饰层升至高潮后散场稍退，单步变化仍小（无硬切）
            assertTrue("ground jump t=$t", kotlin.math.abs(p.ground - prev.ground) < 0.08f)
            assertTrue("decor jump t=$t", kotlin.math.abs(p.decor - prev.decor) < 0.08f)
            assertEquals(0f, p.backdrop, 0.001f)
            prev = p; t += 0.1f
        }
    }

    @Test fun particleCapAndDecorCells() {
        val cap = FestivalEnvironment.ZHONGYUAN.particleCap
        assertTrue(cap in 100..200)
        assertEquals(16, FestivalEnvironment.DECOR_CELLS.size)
        assertTrue(FestivalEnvironment.DECOR_CELLS.all { (x, y) -> x in 0..59 && y in 0..59 })
    }

    /** 集成链路：手动触发入口 festivalById→FestivalInstance→模式判定，中元无视频全程地图事件 */
    @Test fun manualTriggerChainZhongyuanMapEventNoVideo() {
        val f = DefenseConfig.festivalById("zhongyuan")!!
        val inst = DefenseClock.FestivalInstance(f, 1, DefenseClock.defendedKey(1, f.day),
            DefenseClock.dayIndexOf(1, f.day), 0L)
        assertEquals(FestivalEnvironment.OmenMode.MAP_EVENT,
            FestivalEnvironment.resolveMode(inst.festival.id, DefenseConfig.OMEN_VIDEO_ASSETS))
        // S20 中元彻底无视频：无映射、hasOmenVideo=false、其余 8 节日映射齐全
        assertNull(DefenseConfig.OMEN_VIDEO_ASSETS["zhongyuan"])
        assertTrue(!f.hasOmenVideo)
        assertEquals(8, DefenseConfig.OMEN_VIDEO_ASSETS.size)
        assertNotNull(FestivalEnvironment.configFor(inst.festival.id))
        // 全时序不播不预加载
        var tt = 0f
        while (tt <= 15f) {
            val tr = FestivalEnvironment.transition(tt)
            assertTrue("t=$tt", !tr.preloadVideo && !tr.playVideo && tr.videoAlpha == 0f)
            tt += 0.25f
        }
    }

    /** 日历/断点恢复入口：instanceOfKey(day31)→中元动态层；其余节日模式不变 */
    @Test fun calendarAndRestoreChainModes() {
        val zy = DefenseClock.instanceOfKey(DefenseClock.defendedKey(2, 31))!!
        assertEquals("zhongyuan", zy.festival.id)
        assertEquals(FestivalEnvironment.OmenMode.MAP_EVENT,
            FestivalEnvironment.resolveMode(zy.festival.id, DefenseConfig.OMEN_VIDEO_ASSETS))
        for (id in listOf("yuanxiao","qingming","duanwu","qixi","zhongqiu","chongyang","dongzhi","chuxi")) {
            assertEquals(id, FestivalEnvironment.OmenMode.VIDEO,
                FestivalEnvironment.resolveMode(id, DefenseConfig.OMEN_VIDEO_ASSETS))
            assertNotNull(id, DefenseConfig.OMEN_VIDEO_ASSETS[id])
        }
        assertEquals(FestivalEnvironment.OmenMode.QUAKE_ONLY,
            FestivalEnvironment.resolveMode("putong", DefenseConfig.OMEN_VIDEO_ASSETS))
        // 中元有地图事件配置即走地图事件；即使残留视频映射也绝不播视频
        assertEquals(FestivalEnvironment.OmenMode.MAP_EVENT,
            FestivalEnvironment.resolveMode("zhongyuan", mapOf("zhongyuan" to "video/zhongyuan_omen.mp4")))
        assertEquals(FestivalEnvironment.OmenMode.MAP_EVENT,
            FestivalEnvironment.resolveMode("zhongyuan", emptyMap()))
    }

    /** S16 素材清单：8 件分层素材齐全且命名唯一（文件存在性由构建/验收核对） */
    @Test fun s16AssetManifestComplete() {
        assertEquals(35, FestivalEnvironment.ALL_ASSETS.size) // 9 分层素材（含S21地狱底图） + 16 视频远景帧 + 10 扑镜帧
        assertEquals(FestivalEnvironment.ALL_ASSETS.size,
            FestivalEnvironment.ALL_ASSETS.toSet().size)
        for (name in listOf("zhongyuan_backdrop", "zhongyuan_cracked_ground", "zhongyuan_fog",
            "paper_sheet", "decor_lantern_ghost", "decor_brazier",
            "decor_stele", "decor_paper")) {
            assertTrue(name, name in FestivalEnvironment.ALL_ASSETS)
        }
        // 装饰种类与位置一一对应，四种齐全
        assertEquals(FestivalEnvironment.DECOR_CELLS.size,
            FestivalEnvironment.DECOR_KINDS.size)
        assertEquals(4, FestivalEnvironment.DECOR_KINDS.toSet().size)
        assertTrue(FestivalEnvironment.DECOR_KINDS.all {
            it.asset in FestivalEnvironment.ALL_ASSETS && it.heightWorld > 0f
        })
    }

    /** S16 布局：远景鬼门在基地北侧、地面纹理覆盖中心且等距压扁 */
    @Test fun s16LayerLayoutSanity() {
        val bd = FestivalEnvironment.backdropRect()
        val gr = FestivalEnvironment.groundRect()
        assertTrue(bd.width > 2000f && bd.height > 1000f)
        assertTrue(gr.width / gr.height in 1.9f..2.1f)
        // 地面纹理中心与基地中心重合（gridToWorld 29.5,29.5 = 1800,1008）
        assertEquals(1800f, gr.center.x, 1f)
        assertEquals(1008f, gr.center.y, 1f)
        // 远景底边压入基地南侧（百鬼涌入），顶边在北侧之外（血月可见）
        assertTrue(bd.bottom > gr.center.y)
        assertTrue(bd.top < 120f) // 牌坊顶/血月完整入画
        // 鬼火上限加密但仍在过度绘制预算内
        assertTrue(FestivalEnvironment.ZHONGYUAN.particleCap in 160..220)
    }

    /** S17 视频帧：ping-pong 位置域内、速度爬升、高潮扑镜显现后退场 */
    @Test fun s17VideoFrameClock() {
        assertEquals(16, FestivalEnvironment.VID_FRAME_COUNT)
        assertEquals(10, FestivalEnvironment.RUSH_FRAME_COUNT)
        var t = 0f
        while (t <= 15f) {
            val pos = FestivalEnvironment.videoFramePos(t)
            assertTrue("t=$t pos=$pos", pos in 0f..15f)
            t += 0.1f
        }
        // 速度爬升：高潮 1 秒帧位移大于地震期 1 秒（未跨 ping-pong 折返段比较斜率近似）
        val early = FestivalEnvironment.videoFramePos(1f) - FestivalEnvironment.videoFramePos(0f)
        assertTrue(early in 2f..3.5f) // 0.35x * 8fps
        // 扑镜：11s 前不可见，12.3s 峰值，15s 退场近零但不硬切为负
        assertEquals(0f, FestivalEnvironment.rushAlpha(10.9f), 0.001f)
        assertTrue(FestivalEnvironment.rushAlpha(12.3f) > 0.55f)
        assertTrue(FestivalEnvironment.rushAlpha(15f) in 0.05f..0.2f)
        assertEquals(0f, FestivalEnvironment.rushFramePos(11f), 0.001f)
        assertEquals(9f, FestivalEnvironment.rushFramePos(15f), 0.001f)
        // 帧资产命名唯一且在清单内
        assertTrue(FestivalEnvironment.VID_ASSETS.all { it in FestivalEnvironment.ALL_ASSETS })
        assertTrue(FestivalEnvironment.RUSH_ASSETS.all { it in FestivalEnvironment.ALL_ASSETS })
    }

    @Test fun climaxShakeAtSiege() {
        assertEquals(0f, FestivalEnvironment.climaxShake(9f), 0.001f)
        assertTrue(FestivalEnvironment.climaxShake(4.95f) > 0.7f) // 最高山大块撞击冲击
        assertTrue(FestivalEnvironment.climaxShake(12.5f) > 0.3f) // 百鬼围城轻震
        assertEquals(0f, FestivalEnvironment.climaxShake(15f), 0.001f)
    }

    /** S24 状态机：先天崩地裂、再变化九幽炼狱、围城、散场 */
    @Test fun s24CataclysmThenHellStages() {
        assertEquals(FestivalEnvironment.OmenStage.BASE, FestivalEnvironment.stage(-0.1f))
        assertEquals(FestivalEnvironment.OmenStage.CATACLYSM, FestivalEnvironment.stage(0f))
        assertEquals(FestivalEnvironment.OmenStage.CATACLYSM, FestivalEnvironment.stage(6.49f))
        assertEquals(FestivalEnvironment.OmenStage.HELL_TRANSFORM, FestivalEnvironment.stage(6.5f))
        assertEquals(FestivalEnvironment.OmenStage.HELL_TRANSFORM, FestivalEnvironment.stage(10.99f))
        assertEquals(FestivalEnvironment.OmenStage.SIEGE_CLIMAX, FestivalEnvironment.stage(11f))
        assertEquals(FestivalEnvironment.OmenStage.SIEGE_CLIMAX, FestivalEnvironment.stage(13.49f))
        assertEquals(FestivalEnvironment.OmenStage.DISPERSE, FestivalEnvironment.stage(13.5f))
        assertEquals(FestivalEnvironment.OmenStage.BATTLE, FestivalEnvironment.stage(15f))
        assertEquals(6, FestivalEnvironment.OmenStage.values().size)
        // 因果顺序：天崩地裂期黑化为 0、大地崩裂已贯通；九幽期才黑化
        assertEquals(0f, FestivalEnvironment.hellAlpha(
            FestivalEnvironment.DarkStage.OMEN, 5f), 0.001f)
        assertTrue(ZhongyuanTransform.crackProgress(5.5f) > 0.95f)
        assertTrue(FestivalEnvironment.hellAlpha(
            FestivalEnvironment.DarkStage.OMEN, 9f) in 0.3f..0.8f)
        assertEquals(1f, FestivalEnvironment.hellAlpha(
            FestivalEnvironment.DarkStage.OMEN, 11f), 0.001f)
    }

    /** S20 曲线：黑雾永不吞满、无剪影、无视频、轻推高潮后回落、全程无硬切 */
    @Test fun s20TransitionCurvesNoVideo() {
        assertEquals(0f, FestivalEnvironment.transition(2f).blackFog, 0.001f)
        assertTrue(FestivalEnvironment.transition(12f).blackFog in 0.4f..0.56f)
        assertTrue(FestivalEnvironment.transition(15f).blackFog in 0.2f..0.4f) // 稍退不消失
        var prev = FestivalEnvironment.transition(0f); var t = 0.05f
        while (t <= 15f) {
            val cur = FestivalEnvironment.transition(t)
            assertTrue("fog never swallow t=$t", cur.blackFog <= 0.56f)
            assertEquals(0f, cur.silhouette, 0.001f)
            assertEquals(0f, cur.videoAlpha, 0.001f)
            assertTrue(!cur.preloadVideo && !cur.playVideo)
            assertTrue("fog jump t=$t", kotlin.math.abs(cur.blackFog - prev.blackFog) < 0.08f)
            prev = cur; t += 0.05f
        }
        assertTrue(FestivalEnvironment.transition(6.5f).pushZoom in 1.02f..1.03f) // 天崩地裂慢推
        assertTrue(FestivalEnvironment.transition(9f).pushZoom > 1.03f)
        assertTrue(FestivalEnvironment.transition(12.5f).pushZoom in 1.03f..1.05f)
        assertEquals(1f, FestivalEnvironment.transition(15f).pushZoom, 0.001f)
    }

    // ---------------- S21 边界钳制 / 刀山火海 / 防守全程暗黑 ----------------

    @Test fun s21EntitiesClampedInsideDiamond() {
        // 全时序扫描：鬼影/村民/锚点粒子/锚点恒在菱形安全区内，不穿背景
        val anchors = ZhongyuanMapEvent.anchors(
            listOf(28 to 28, 20 to 24, 36 to 32, 24 to 36, 40 to 20, 16 to 40, 44 to 44, 8 to 8)
        )
        for (a in anchors) assertTrue("anchor $a",
            ZhongyuanMapEvent.insideDiamond(a.gx, a.gy))
        var t = 0f
        while (t <= 15f) {
            for (g in ZhongyuanMapEvent.ghostsAt(t, 1000f)) {
                assertTrue("ghost t=$t ${g.gx},${g.gy}",
                    ZhongyuanMapEvent.insideDiamond(g.gx, g.gy))
            }
            for (vi in 0 until ZhongyuanMapEvent.VILLAGER_COUNT) {
                val v = ZhongyuanMapEvent.villager(vi, 1000f, t)
                assertTrue("villager t=$t", ZhongyuanMapEvent.insideDiamond(v.gx, v.gy))
                val amb = ZhongyuanMapEvent.villager(vi, 1000f + t * 7f, null)
                assertTrue("villagerAmbient", ZhongyuanMapEvent.insideDiamond(amb.gx, amb.gy))
            }
            for (pt in ZhongyuanMapEvent.anchoredParticles(anchors, t)) {
                assertTrue("particle t=$t ${pt.gx},${pt.gy}",
                    ZhongyuanMapEvent.insideDiamond(pt.gx, pt.gy))
            }
            t += 0.25f
        }
        // 边缘飞入自菱形边缘进入：出生点贴边（距边 <=1 格内侧）
        val edge = ZhongyuanMapEvent.SPAWNS.filter {
            it.source == ZhongyuanMapEvent.GhostSource.EDGE
        }
        assertEquals(3, edge.size)
        for (e in edge) {
            assertTrue("edge spawn $e", ZhongyuanMapEvent.insideDiamond(e.gx, e.gy))
            assertTrue("edge贴边 $e",
                e.gx <= ZhongyuanMapEvent.BOUND_MIN + 0.01f ||
                e.gy <= ZhongyuanMapEvent.BOUND_MIN + 0.01f ||
                e.gx >= ZhongyuanMapEvent.BOUND_MAX - 0.01f ||
                e.gy >= ZhongyuanMapEvent.BOUND_MAX - 0.01f)
        }
        // clamp 纯函数极值
        val (cx, cy) = ZhongyuanMapEvent.clampToDiamond(-50f, 200f)
        assertTrue(ZhongyuanMapEvent.insideDiamond(cx, cy))
    }

    @Test fun s21HellAlphaOmenDefenseRetreat() {
        val omen = FestivalEnvironment.DarkStage.OMEN
        val def = FestivalEnvironment.DarkStage.DEFENSE
        val ret = FestivalEnvironment.DarkStage.RETREAT
        // S24：天崩地裂期不黑化，6 秒后渐进黑化不硬切，11 秒全黑保持
        assertEquals(0f, FestivalEnvironment.hellAlpha(omen, 0f), 0.001f)
        assertEquals(0f, FestivalEnvironment.hellAlpha(omen, 6f), 0.001f)
        var prev = 0f; var t = 6f
        while (t <= 15f) {
            val a = FestivalEnvironment.hellAlpha(omen, t)
            assertTrue("hell monotonic t=$t", a >= prev - 0.001f)
            assertTrue("hell no hard cut t=$t", a - prev < 0.08f)
            prev = a; t += 0.25f
        }
        assertEquals(1f, FestivalEnvironment.hellAlpha(omen, 15f), 0.001f)
        // 防守全程恒全黑（任意时长不消退）
        for (dt in listOf(0f, 30f, 120f, 600f)) {
            assertEquals(1f, FestivalEnvironment.hellAlpha(def, dt), 0.001f)
            val ph = FestivalEnvironment.darkPhase(def, dt)
            assertTrue(ph.tone > 0.8f && ph.ground > 0.8f && ph.particle > 0.5f)
        }
        // 成功后渐退：4 秒溶解至 0，中途单调递减
        assertEquals(1f, FestivalEnvironment.hellAlpha(ret, 0f), 0.001f)
        assertTrue(FestivalEnvironment.hellAlpha(ret, 2f) in 0.3f..0.7f)
        assertEquals(0f, FestivalEnvironment.hellAlpha(ret,
            FestivalEnvironment.RETREAT_SEC), 0.001f)
        assertEquals(0f, FestivalEnvironment.darkPhase(ret,
            FestivalEnvironment.RETREAT_SEC).tone, 0.001f)
        assertEquals(0f, FestivalEnvironment.hellAlpha(
            FestivalEnvironment.DarkStage.NONE, 10f), 0.001f)
        // 地狱底图素材已注册清单
        assertTrue(FestivalEnvironment.ALL_ASSETS.contains(
            FestivalEnvironment.ASSET_HELL_PLATE))
    }

    /** S22 删圆圈：焦土裂纹纹理替代符文地面，旧符文纹理不再注册 */
    @Test fun s22NoRuneGroundAsset() {
        assertTrue("zhongyuan_cracked_ground" in FestivalEnvironment.ALL_ASSETS)
        assertTrue("zhongyuan_ground" !in FestivalEnvironment.ALL_ASSETS)
        assertEquals(ZhongyuanTransform.ASSET_CRACKED_GROUND,
            FestivalEnvironment.ASSET_GROUND)
    }

    /** S22 地质灾变时序：崩塌/破裂/岩浆依次起、全程连续无硬切、防守保持 */
    @Test fun s22TransformTimelineContinuous() {
        assertEquals(0f, ZhongyuanTransform.crackProgress(0f), 0.001f)
        assertEquals(0f, ZhongyuanTransform.collapseIntensity(0f), 0.001f)
        assertEquals(0f, ZhongyuanTransform.lavaIntensity(1.5f), 0.001f)
        // 大地崩裂是天崩地裂期主角：3s 过半、5.5s 全网贯通（黑化之前）
        assertTrue(ZhongyuanTransform.crackProgress(3f) > 0.5f)
        assertEquals(1f, ZhongyuanTransform.crackProgress(5.5f), 0.001f)
        assertTrue(ZhongyuanTransform.collapseIntensity(4f) > 0.9f)
        assertTrue(ZhongyuanTransform.lavaIntensity(12f) > 0.9f)
        // 防守期（t>15）岩浆保持涌动、裂纹全开，不消退
        assertTrue(ZhongyuanTransform.lavaIntensity(120f) > 0.9f)
        assertEquals(1f, ZhongyuanTransform.crackProgress(120f), 0.001f)
        // 帧间连续：0.1s 步进各强度增量 <0.05（丝滑无跳变）
        var t = 0f
        var pc = 0f; var pk = 0f; var pl = 0f; var ps = 0f
        while (t <= 15f) {
            val c = ZhongyuanTransform.crackProgress(t)
            val k = ZhongyuanTransform.collapseIntensity(t)
            val l = ZhongyuanTransform.lavaIntensity(t)
            val sc = ZhongyuanTransform.scorchedAlpha(t)
            assertTrue("crack jump t=$t", kotlin.math.abs(c - pc) < 0.05f)
            assertTrue("collapse jump t=$t", kotlin.math.abs(k - pk) < 0.05f)
            assertTrue("lava jump t=$t", kotlin.math.abs(l - pl) < 0.05f)
            assertTrue("scorched jump t=$t", kotlin.math.abs(sc - ps) < 0.05f)
            pc = c; pk = k; pl = l; ps = sc; t += 0.1f
        }
    }

    /** S22 裂纹网络：逐段蔓延（非整网同时出现）、全钳制菱形内、张开滞后显现 */
    @Test fun s22CrackNetworkSpreadsInsideDiamond() {
        val cracks = ZhongyuanTransform.CRACKS
        assertTrue("crack count ${cracks.size}", cracks.size > 150)
        for (seg in cracks) {
            assertTrue(ZhongyuanMapEvent.insideDiamond(seg.x0, seg.y0))
            assertTrue(ZhongyuanMapEvent.insideDiamond(seg.x1, seg.y1))
            assertTrue(seg.width > 0f)
        }
        // 蔓延：1.2s 只显现一小部分，3.5s 过半，6s 全部（天崩地裂期内贯通）
        fun revealed(t: Float) = cracks.count {
            ZhongyuanTransform.segReveal(it, t) > 0.5f }
        assertTrue(revealed(1.2f) < cracks.size / 3)
        assertTrue(revealed(3.5f) > cracks.size / 2)
        assertEquals(cracks.size, revealed(6f))
        // 张开滞后于显现（裂口先出现、后张开透岩浆）
        for (seg in cracks) {
            assertTrue(ZhongyuanTransform.segOpen(seg, seg.revealSec) < 0.2f)
            assertEquals(1f, ZhongyuanTransform.segOpen(seg, seg.revealSec + 3f), 0.001f)
        }
    }

    /** S24 山体破碎分级：只有最高的山断大块、其余掉碎片、落点避菱形 */
    @Test fun s24MountainGradingBigOnlyTallest() {
        val chunks = ZhongyuanTransform.MOUNTAIN_CHUNKS
        val big = chunks.filter { it.kind == ZhongyuanTransform.ChunkKind.BIG }
        val shards = chunks.filter { it.kind == ZhongyuanTransform.ChunkKind.SHARD }
        assertEquals(1, big.size) // 只有最高的山断大块
        assertEquals("r_tall", big[0].id)
        assertTrue("shards ${shards.size}", shards.size >= 8)
        // 大块明显大于任何碎片（面积 3 倍以上），碎片小而多
        val bigArea = big[0].plateW * big[0].plateH
        for (sh in shards) assertTrue(sh.plateW * sh.plateH < bigArea / 3f)
        // 最高山：大块切口顶边最高（plateY 最小）
        assertEquals(big[0].plateY, chunks.minOf { it.plateY }, 0.001f)
        for (c in chunks) {
            assertTrue(c.poly.size >= 10)
            // 落点避开菱形地图：堆积多边形每点都不在菱形内（大块尤其）
            for ((x, y) in ZhongyuanTransform.chunkLandedPoly(c)) {
                assertTrue("${c.id} landed in diamond $x,$y",
                    !ZhongyuanTransform.plateInDiamond(x, y))
            }
            // 静止零偏移、剥离前震颤未坠、重力加速、堆积留存
            val rest = ZhongyuanTransform.chunkState(c, 0f)
            assertEquals(0f, rest.dx, 0.001f); assertEquals(0f, rest.dy, 0.001f)
            val trem = ZhongyuanTransform.chunkState(c, c.detachSec - 0.3f)
            assertTrue(trem.tremble > 0.5f && trem.dy < 5f)
            val tFall = ZhongyuanTransform.fallDuration(c)
            val d1 = ZhongyuanTransform.chunkState(c, c.detachSec + tFall * 0.5f).dy
            val d2 = ZhongyuanTransform.chunkState(c, c.detachSec + tFall).dy
            assertTrue("gravity accel $d1 $d2", d2 - d1 > d1)
            for (t in listOf(60f, 300f)) {
                val pile = ZhongyuanTransform.chunkState(c, t)
                assertTrue(pile.landed)
                assertEquals(c.fallPx, pile.dy, 0.5f) // 无动画片弹跳，沉降静止
                assertEquals(1f, pile.detached, 0.001f)
                assertTrue(pile.impact <= 0.01f)
            }
            val hit = ZhongyuanTransform.chunkState(c, c.detachSec + tFall + 0.05f)
            assertTrue(hit.impact > 0.5f)
            // 双版本素材命名：天崩地裂世界版 / 九幽地狱版
            assertTrue(c.worldAsset.startsWith("wchunk_"))
            assertTrue(c.hellAsset.startsWith("mchunk_"))
        }
        // 节奏：碎片先掉（天崩地裂期）、大块后断，6.5s 前全部堆积
        assertTrue(shards.all { it.detachSec < big[0].detachSec })
        assertTrue(big[0].detachSec in 3.5f..4.5f)
        assertTrue(ZhongyuanTransform.allChunksLanded(6.5f))
        assertTrue(!ZhongyuanTransform.allChunksLanded(3f))
        for ((gx, gy) in ZhongyuanTransform.LAVA_NODES) {
            assertTrue(ZhongyuanMapEvent.insideDiamond(gx, gy))
        }
    }
}
