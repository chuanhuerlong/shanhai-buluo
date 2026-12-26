package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 不同兽潮差异化征兆的可测部分：每节日征兆配置非空且互不相同，
 * 抖幅分级除夕 > 中元 > 重阳 > 元宵（除夕最强、元宵最轻），
 * 中元环境征兆最强（最暗/最久/黑雾侵蚀/灯火熄灭），文案不写倒计时。
 * 绘制效果本身在 ui/defense/OmenOverlay 按这些参数程序化实现。
 */
class OmenConfigTest {

    private fun festival(id: String) = DefenseConfig.festivalById(id)!!

    @Test
    fun every_festival_omen_config_non_empty() {
        assertEquals(9, DefenseConfig.FESTIVALS.size)
        for (f in DefenseConfig.FESTIVALS) {
            assertTrue(f.id, f.omenParticleCount > 0)
            assertTrue(f.id, f.omenTintArgb != 0L)
            assertTrue(f.id, f.omenParticleColorArgb != 0L)
            assertTrue(f.id, f.omenSecondaryColorArgb != 0L)
            assertTrue(f.id, f.omenTintAlpha in 0.01f..1f)
            assertTrue(f.id, f.omenDarkness in 0.01f..1f)
            assertTrue(f.id, f.quakeAmplitudeDp > 0f)
            assertTrue(f.id, f.quakeBurstMs > 0L)
            assertTrue(f.id, f.omenEnvDurationMs > 0L)
            assertTrue(f.id, f.omenCaption.isNotBlank())
            assertTrue(f.id, f.quakeCaption.isNotBlank())
            // 征兆文案只写现象，不写倒计时
            assertFalse(f.id, f.omenCaption.contains("分钟"))
            assertFalse(f.id, f.quakeCaption.contains("分钟"))
            assertFalse(f.id, f.omenCaption.contains("倒计时"))
            assertFalse(f.id, f.quakeCaption.contains("倒计时"))
        }
    }

    @Test
    fun omen_configs_differentiated_per_festival() {
        // 表现变体/粒子类型/色调九节日互不相同
        assertEquals(9, DefenseConfig.FESTIVALS.map { it.omenKind }.toSet().size)
        assertEquals(9, DefenseConfig.FESTIVALS.map { it.omenParticle }.toSet().size)
        assertEquals(9, DefenseConfig.FESTIVALS.map { it.omenTintArgb }.toSet().size)
    }

    @Test
    fun quake_amplitude_grading() {
        val yuanxiao = festival("yuanxiao")
        val chongyang = festival("chongyang")
        val zhongyuan = festival("zhongyuan")
        val chuxi = festival("chuxi")
        // 定案分级：元宵轻 < 重阳中 < 中元强 < 除夕最强
        assertTrue(yuanxiao.quakeAmplitudeDp < chongyang.quakeAmplitudeDp)
        assertTrue(chongyang.quakeAmplitudeDp < zhongyuan.quakeAmplitudeDp)
        assertTrue(zhongyuan.quakeAmplitudeDp < chuxi.quakeAmplitudeDp)
        assertEquals(
            DefenseConfig.FESTIVALS.maxOf { it.quakeAmplitudeDp },
            chuxi.quakeAmplitudeDp, 0.001f
        )
        assertEquals(
            DefenseConfig.FESTIVALS.minOf { it.quakeAmplitudeDp },
            yuanxiao.quakeAmplitudeDp, 0.001f
        )
        // 抖动持续时长同序
        assertTrue(yuanxiao.quakeBurstMs < chongyang.quakeBurstMs)
        assertTrue(chongyang.quakeBurstMs < zhongyuan.quakeBurstMs)
        assertTrue(zhongyuan.quakeBurstMs < chuxi.quakeBurstMs)
    }

    @Test
    fun zhongyuan_strongest_environment_omen() {
        val zhongyuan = festival("zhongyuan")
        assertEquals(
            DefenseConfig.FESTIVALS.maxOf { it.omenDarkness },
            zhongyuan.omenDarkness, 0.001f
        )
        assertEquals(
            DefenseConfig.FESTIVALS.maxOf { it.omenEnvDurationMs },
            zhongyuan.omenEnvDurationMs
        )
        assertEquals(DefenseConfig.OmenKind.GHOST_GATE, zhongyuan.omenKind)
        assertEquals(DefenseConfig.OmenEdge.BLACK_MIST_ERODE, zhongyuan.omenEdge)
        assertEquals(
            DefenseConfig.OmenBuildingEffect.LIGHTS_OUT,
            zhongyuan.omenBuildingEffect
        )
        assertEquals(DefenseConfig.QuakePattern.IRREGULAR, zhongyuan.quakePattern)
    }

    @Test
    fun festival_specific_omen_effects() {
        // 除夕：年兽脚印震动（抖屏最强）
        assertEquals(DefenseConfig.QuakePattern.FOOTSTEP, festival("chuxi").quakePattern)
        assertEquals(DefenseConfig.OmenParticle.FIRECRACKER, festival("chuxi").omenParticle)
        // 冬至：霜冻爬建筑 + 边缘霜冻
        assertEquals(
            DefenseConfig.OmenBuildingEffect.FROST_EDGE,
            festival("dongzhi").omenBuildingEffect
        )
        assertEquals(DefenseConfig.OmenEdge.FROST_CREEP, festival("dongzhi").omenEdge)
        assertEquals(DefenseConfig.OmenParticle.SNOWFLAKE, festival("dongzhi").omenParticle)
        // 元宵：灯笼摇曳 + 建筑灯火忽明忽暗
        assertEquals(DefenseConfig.OmenParticle.LANTERN_SWAY, festival("yuanxiao").omenParticle)
        assertEquals(
            DefenseConfig.OmenBuildingEffect.LANTERN_FLICKER,
            festival("yuanxiao").omenBuildingEffect
        )
        // 清明纸灰 / 端午雨幕水纹 / 七夕星尘 / 中秋桂花 / 重阳落石尘
        assertEquals(DefenseConfig.OmenParticle.PAPER_ASH, festival("qingming").omenParticle)
        assertEquals(DefenseConfig.OmenParticle.RAIN_RIPPLE, festival("duanwu").omenParticle)
        assertEquals(DefenseConfig.OmenParticle.STARDUST, festival("qixi").omenParticle)
        assertEquals(DefenseConfig.OmenParticle.OSMANTHUS, festival("zhongqiu").omenParticle)
        assertEquals(DefenseConfig.OmenParticle.ROCK_DUST, festival("chongyang").omenParticle)
        assertEquals(DefenseConfig.QuakePattern.RUMBLE, festival("chongyang").quakePattern)
    }
}
