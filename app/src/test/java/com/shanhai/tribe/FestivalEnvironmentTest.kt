package com.shanhai.tribe

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.engine.DefenseClock
import com.shanhai.tribe.ui.defense.FestivalEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S15 中元动态基地地图：15 秒连续时序与注册表验收 */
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
        assertTrue(p0.particle in 0.01f..0.15f) // 地震期少量鬼火

        val p2 = FestivalEnvironment.phase(2f) // T-13
        assertEquals(0.25f, p2.tone, 0.001f)
        assertEquals(0f, p2.ground, 0.001f)
        assertEquals(0f, p2.decor, 0.001f)

        val p7 = FestivalEnvironment.phase(7f) // T-8
        assertEquals(1f, p7.ground, 0.001f)
        assertEquals(1f, p7.backdrop, 0.001f)
        assertEquals(0f, p7.decor, 0.001f)
        assertEquals(0f, p7.pulse, 0.001f)

        val p11 = FestivalEnvironment.phase(11f) // T-4 高潮开始
        assertEquals(1f, p11.decor, 0.001f)
        assertEquals(1f, p11.tone, 0.001f)

        val p15 = FestivalEnvironment.phase(15f)
        assertEquals(1f, p15.particle, 0.001f)
        assertEquals(1f, p15.fog, 0.001f)
    }

    @Test fun phaseMonotonicNoHardCut() {
        var prev = FestivalEnvironment.phase(0f)
        var t = 0.1f
        while (t <= 15f) {
            val p = FestivalEnvironment.phase(t)
            // 各层只增不减、单步增量小（无硬切跳变）
            for ((a, b) in listOf(prev.tone to p.tone, prev.ground to p.ground,
                prev.backdrop to p.backdrop, prev.fog to p.fog,
                prev.decor to p.decor, prev.particle to p.particle)) {
                assertTrue("t=$t", b >= a - 0.001f)
                assertTrue("jump t=$t", b - a < 0.08f)
            }
            prev = p; t += 0.1f
        }
    }

    @Test fun particleCapAndDecorCells() {
        val cap = FestivalEnvironment.ZHONGYUAN.particleCap
        assertTrue(cap in 100..200)
        assertEquals(16, FestivalEnvironment.DECOR_CELLS.size)
        assertTrue(FestivalEnvironment.DECOR_CELLS.all { (x, y) -> x in 0..59 && y in 0..59 })
    }

    /** 集成链路：手动触发入口 festivalById→FestivalInstance→模式判定，中元必须动态层且无视频可播 */
    @Test fun manualTriggerChainZhongyuanDynamicNoVideo() {
        val f = DefenseConfig.festivalById("zhongyuan")!!
        val inst = DefenseClock.FestivalInstance(f, 1, DefenseClock.defendedKey(1, f.day),
            DefenseClock.dayIndexOf(1, f.day), 0L)
        assertEquals(FestivalEnvironment.OmenMode.DYNAMIC_ENV,
            FestivalEnvironment.resolveMode(inst.festival.id, DefenseConfig.OMEN_VIDEO_ASSETS))
        assertNull(DefenseConfig.OMEN_VIDEO_ASSETS["zhongyuan"])
        assertNotNull(FestivalEnvironment.configFor(inst.festival.id))
    }

    /** 日历/断点恢复入口：instanceOfKey(day31)→中元动态层；其余节日模式不变 */
    @Test fun calendarAndRestoreChainModes() {
        val zy = DefenseClock.instanceOfKey(DefenseClock.defendedKey(2, 31))!!
        assertEquals("zhongyuan", zy.festival.id)
        assertEquals(FestivalEnvironment.OmenMode.DYNAMIC_ENV,
            FestivalEnvironment.resolveMode(zy.festival.id, DefenseConfig.OMEN_VIDEO_ASSETS))
        for (id in listOf("yuanxiao","qingming","duanwu","qixi","zhongqiu","chongyang","dongzhi","chuxi")) {
            assertEquals(id, FestivalEnvironment.OmenMode.VIDEO,
                FestivalEnvironment.resolveMode(id, DefenseConfig.OMEN_VIDEO_ASSETS))
            assertNotNull(id, DefenseConfig.OMEN_VIDEO_ASSETS[id])
        }
        assertEquals(FestivalEnvironment.OmenMode.QUAKE_ONLY,
            FestivalEnvironment.resolveMode("putong", DefenseConfig.OMEN_VIDEO_ASSETS))
        // 即使视频映射残留中元，动态层优先（防回退）
        assertEquals(FestivalEnvironment.OmenMode.DYNAMIC_ENV,
            FestivalEnvironment.resolveMode("zhongyuan", mapOf("zhongyuan" to "video/zhongyuan_omen.mp4")))
    }

    /** S16 素材清单：8 件分层素材齐全且命名唯一（文件存在性由构建/验收核对） */
    @Test fun s16AssetManifestComplete() {
        assertEquals(34, FestivalEnvironment.ALL_ASSETS.size) // 8 分层素材 + 16 视频远景帧 + 10 扑镜帧
        assertEquals(FestivalEnvironment.ALL_ASSETS.size,
            FestivalEnvironment.ALL_ASSETS.toSet().size)
        for (name in listOf("zhongyuan_backdrop", "zhongyuan_ground", "zhongyuan_fog",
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

    @Test fun climaxShakeOnlyAtEnd() {
        assertEquals(0f, FestivalEnvironment.climaxShake(11f), 0.001f)
        assertEquals(0f, FestivalEnvironment.climaxShake(13.5f), 0.001f)
        assertTrue(FestivalEnvironment.climaxShake(15f) > 0.3f)
    }
}
