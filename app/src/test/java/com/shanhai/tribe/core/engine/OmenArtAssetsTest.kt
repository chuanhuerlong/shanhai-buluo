package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.OmenArtAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 兽潮征兆素材包映射：九节日 + 通用共 44 件，命名 omen_<festival>_<name>，
 * 缺任一关键素材回退程序化绘制，序列帧下标钳制。
 */
class OmenArtAssetsTest {

    @Test
    fun all_festivals_have_art_slots() {
        for (f in DefenseConfig.FESTIVALS) {
            val slots = OmenArtAssets.SLOTS[f.id]
            assertTrue(f.id, !slots.isNullOrEmpty())
        }
        assertEquals(44, OmenArtAssets.ALL_FILES.size)
        assertEquals(44, OmenArtAssets.ALL_FILES.toSet().size)
    }

    @Test
    fun file_names_follow_convention() {
        for ((festival, slots) in OmenArtAssets.SLOTS) {
            for ((slot, file) in slots) {
                assertTrue(file, file.startsWith("omen_${festival}_"))
                assertEquals(file, OmenArtAssets.fileName(festival, slot))
            }
        }
        assertNull(OmenArtAssets.fileName("yuanxiao", "gate_frame"))
        assertNull(OmenArtAssets.fileName("unknown", "spark"))
    }

    @Test
    fun use_art_requires_all_slots() {
        val all = OmenArtAssets.ALL_FILES.toSet()
        for (f in DefenseConfig.FESTIVALS) {
            assertTrue(f.id, OmenArtAssets.useArt(f.id, all))
            // 缺任一关键素材 -> 回退程序化
            val oneMissing = all - OmenArtAssets.SLOTS[f.id]!!.values.first()
            assertFalse(f.id, OmenArtAssets.useArt(f.id, oneMissing))
            assertFalse(f.id, OmenArtAssets.useArt(f.id, emptySet()))
        }
        assertFalse(OmenArtAssets.useArt("unknown", all))
    }

    @Test
    fun strip_frame_clamped() {
        assertEquals(0, OmenArtAssets.stripFrame("ripple_strip", 0f))
        assertEquals(7, OmenArtAssets.stripFrame("ripple_strip", 1f))
        assertEquals(5, OmenArtAssets.stripFrame("firecracker_strip", 0.99f))
        assertEquals(0, OmenArtAssets.stripFrame("firecracker_strip", -1f))
        assertEquals(0, OmenArtAssets.stripFrame("not_a_strip", 0.5f))
        // 序列帧拼条宽度 = 帧数 × 单帧宽
        for ((_, spec) in OmenArtAssets.STRIPS) {
            assertTrue(spec.first > 1 && spec.second > 0 && spec.third > 0)
        }
    }
}
